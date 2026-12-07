#include <jni.h>
#include <poll.h>
#include <unistd.h>
#include <fcntl.h>
#include <pthread.h>

#include <atomic>
#include <cstdint>
#include <cstring>
#include <deque>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "src/include/config.h"
#include "src/frontend/terminaloverlay.h"
#include "src/network/networktransport-impl.h"
#include "src/statesync/completeterminal.h"
#include "src/statesync/user.h"
#include "src/terminal/terminaldisplay.h"
#include "src/util/timestamp.h"

// Android targets libghostty.so (xterm-256color/truecolor with ECH, BCE, OSC title),
// so Display does not need desktop ncurses/terminfo lookup.
Terminal::Display::Display( bool /* use_environment */ )
  : has_ech( true ), has_bce( true ), has_title( true ), smcup( nullptr ), rmcup( nullptr )
{}

namespace {

using MoshTransport = Network::Transport<Network::UserStream, Terminal::Complete>;

struct HcMoshSession {
    std::string host;
    std::string port;
    std::string key;

    std::atomic<bool> running{ false };
    std::atomic<bool> repaint_requested{ false };
    std::atomic<int> roam_count{ 0 };
    std::atomic<int> last_srtt_ms{ 0 };
    std::atomic<int64_t> last_heard_ms{ 0 };
    std::atomic<int64_t> remote_state_num{ 0 };
    std::atomic<int64_t> pending_states{ 0 };

    int wake_pipe[2]{ -1, -1 };

    std::mutex input_mu;
    std::deque<std::string> pending_inputs;
    bool pending_resize{ false };
    int target_cols{ 80 };
    int target_rows{ 24 };

    std::mutex output_mu;
    std::string pending_output;
    std::string last_error;

    pthread_t thread{};
    bool thread_started{ false };

    void wake() {
        if (wake_pipe[1] >= 0) {
            uint8_t b = 1;
            ssize_t ignored = ::write(wake_pipe[1], &b, 1);
            (void)ignored;
        }
    }

    void drain_wake() {
        if (wake_pipe[0] >= 0) {
            uint8_t buf[64];
            while (::read(wake_pipe[0], buf, sizeof(buf)) > 0) {}
        }
    }
};

static void* mosh_thread_main(void* arg) {
    auto* s = static_cast<HcMoshSession*>(arg);
    try {
        int cols = s->target_cols > 0 ? s->target_cols : 80;
        int rows = s->target_rows > 0 ? s->target_rows : 24;

        Terminal::Display display(false);
        Terminal::Framebuffer local_fb(cols, rows);
        Terminal::Framebuffer new_state(1, 1);
        Overlay::OverlayManager overlays;

        Network::UserStream blank;
        Terminal::Complete local_terminal(cols, rows);
        auto network = std::make_shared<MoshTransport>(
            blank,
            local_terminal,
            s->key.c_str(),
            s->host.c_str(),
            s->port.c_str()
        );
        network->set_send_delay(1);
        network->get_current_state().push_back(Parser::Resize(cols, rows));

        // Emit initial frame setup to libghostty.so
        {
            std::string init_frame = display.open();
            init_frame += display.new_frame(false, local_fb, local_fb);
            std::lock_guard<std::mutex> lk(s->output_mu);
            s->pending_output += init_frame;
        }

        auto emit_frame = [&]() {
            new_state = network->get_latest_remote_state().state.get_fb();
            overlays.apply(new_state);
            bool initialized = !s->repaint_requested.exchange(false);
            const std::string diff = display.new_frame(initialized, local_fb, new_state);
            if (!diff.empty()) {
                std::lock_guard<std::mutex> lk(s->output_mu);
                s->pending_output += diff;
            }
            local_fb = new_state;
        };

        while (s->running.load()) {
            // 1. Drain queued keystrokes & resize events from JNI callers
            {
                std::deque<std::string> batch;
                bool do_resize = false;
                int r_cols = cols, r_rows = rows;
                {
                    std::lock_guard<std::mutex> lk(s->input_mu);
                    batch.swap(s->pending_inputs);
                    if (s->pending_resize) {
                        do_resize = true;
                        r_cols = s->target_cols;
                        r_rows = s->target_rows;
                        s->pending_resize = false;
                    }
                }

                if (do_resize && r_cols > 0 && r_rows > 0) {
                    cols = r_cols;
                    rows = r_rows;
                    network->get_current_state().push_back(Parser::Resize(cols, rows));
                    overlays.get_prediction_engine().reset();
                    s->repaint_requested.store(true);
                }

                if (!batch.empty() && !network->shutdown_in_progress()) {
                    overlays.get_prediction_engine().set_local_frame_sent(network->get_sent_state_last());
                    for (const auto& chunk : batch) {
                        bool paste = chunk.size() > 100;
                        if (paste) {
                            overlays.get_prediction_engine().reset();
                        }
                        for (char c : chunk) {
                            if (!paste) {
                                overlays.get_prediction_engine().new_user_byte(c, local_fb);
                            }
                            network->get_current_state().push_back(Parser::UserByte(c));
                        }
                    }
                    emit_frame();
                }
            }

            // 2. Run official Mosh Transport tick (transmits encrypted OCB3 SSP diffs, retransmits, port-hops)
            try {
                network->tick();
            } catch (const Network::NetworkException& ne) {
                std::lock_guard<std::mutex> lk(s->output_mu);
                s->last_error = ne.what();
            }

            // 3. Update live telemetry
            uint64_t now_ts = Network::timestamp();
            uint64_t latest_ts = network->get_latest_remote_state().timestamp;
            s->remote_state_num.store(static_cast<int64_t>(network->get_remote_state_num()));
            s->last_srtt_ms.store(static_cast<int>(network->send_interval()));
            if (latest_ts > 0 && now_ts >= latest_ts) {
                s->last_heard_ms.store(static_cast<int64_t>(now_ts - latest_ts));
            }
            int64_t pending = static_cast<int64_t>(network->get_sent_state_last())
                - static_cast<int64_t>(network->get_sent_state_acked());
            s->pending_states.store(pending > 0 ? pending : 0);

            // 4. Wait on official Mosh UDP sockets + wake pipe
            const std::vector<int> fds = network->fds();
            std::vector<struct pollfd> pfds;
            pfds.reserve(fds.size() + 1);
            struct pollfd wake_pfd{};
            wake_pfd.fd = s->wake_pipe[0];
            wake_pfd.events = POLLIN;
            pfds.push_back(wake_pfd);

            for (int fd : fds) {
                struct pollfd p{};
                p.fd = fd;
                p.events = POLLIN;
                pfds.push_back(p);
            }

            int wait_ms = std::min(network->wait_time(), overlays.wait_time());
            if (wait_ms < 0 || wait_ms > 250) wait_ms = 250;

            int rc = ::poll(pfds.data(), static_cast<nfds_t>(pfds.size()), wait_ms);
            if (rc > 0) {
                if (pfds[0].revents & POLLIN) {
                    s->drain_wake();
                }
                bool any_net = false;
                for (size_t i = 1; i < pfds.size(); ++i) {
                    if (pfds[i].revents & POLLIN) {
                        any_net = true;
                        break;
                    }
                }
                if (any_net) {
                    try {
                        network->recv();
                        overlays.get_notification_engine().server_heard(network->get_latest_remote_state().timestamp);
                        overlays.get_notification_engine().server_acked(network->get_sent_state_acked_timestamp());
                        overlays.get_prediction_engine().set_local_frame_acked(network->get_sent_state_acked());
                        overlays.get_prediction_engine().set_send_interval(network->send_interval());
                        overlays.get_prediction_engine().set_local_frame_late_acked(
                            network->get_latest_remote_state().state.get_echo_ack()
                        );
                        emit_frame();
                    } catch (const Network::NetworkException& ne) {
                        std::lock_guard<std::mutex> lk(s->output_mu);
                        s->last_error = ne.what();
                    } catch (const Crypto::CryptoException& ce) {
                        std::lock_guard<std::mutex> lk(s->output_mu);
                        s->last_error = ce.text;
                    }
                }
            }
        }

        if (network->has_remote_addr() && !network->shutdown_in_progress()) {
            network->start_shutdown();
            network->tick();
        }
    } catch (const std::exception& ex) {
        std::lock_guard<std::mutex> lk(s->output_mu);
        s->last_error = ex.what();
    } catch (...) {
        std::lock_guard<std::mutex> lk(s->output_mu);
        s->last_error = "Unexpected native mosh error";
    }
    return nullptr;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_dev_herdr_core_transport_MoshNativeClient_nativeStart(
    JNIEnv* env,
    jclass /* clazz */,
    jstring host,
    jint port,
    jstring key,
    jint cols,
    jint rows
) {
    if (!host || !key) return 0;
    const char* host_c = env->GetStringUTFChars(host, nullptr);
    const char* key_c = env->GetStringUTFChars(key, nullptr);

    auto* s = new HcMoshSession();
    s->host = host_c ? host_c : "";
    s->port = std::to_string(port);
    s->key = key_c ? key_c : "";
    s->target_cols = cols > 0 ? cols : 80;
    s->target_rows = rows > 0 ? rows : 24;

    if (host_c) env->ReleaseStringUTFChars(host, host_c);
    if (key_c) env->ReleaseStringUTFChars(key, key_c);

    if (::pipe(s->wake_pipe) != 0) {
        delete s;
        return 0;
    }
    ::fcntl(s->wake_pipe[0], F_SETFL, O_NONBLOCK);
    ::fcntl(s->wake_pipe[1], F_SETFL, O_NONBLOCK);

    s->running.store(true);
    if (::pthread_create(&s->thread, nullptr, mosh_thread_main, s) != 0) {
        ::close(s->wake_pipe[0]);
        ::close(s->wake_pipe[1]);
        delete s;
        return 0;
    }
    s->thread_started = true;
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT void JNICALL
Java_dev_herdr_core_transport_MoshNativeClient_nativeSendInput(
    JNIEnv* env, jclass /* clazz */, jlong handle, jbyteArray data
) {
    auto* s = reinterpret_cast<HcMoshSession*>(handle);
    if (!s || !data) return;
    jsize len = env->GetArrayLength(data);
    if (len <= 0) return;
    std::string chunk(static_cast<size_t>(len), '\0');
    env->GetByteArrayRegion(data, 0, len, reinterpret_cast<jbyte*>(&chunk[0]));
    {
        std::lock_guard<std::mutex> lk(s->input_mu);
        s->pending_inputs.push_back(std::move(chunk));
    }
    s->wake();
}

JNIEXPORT void JNICALL
Java_dev_herdr_core_transport_MoshNativeClient_nativeResize(
    JNIEnv* /* env */, jclass /* clazz */, jlong handle, jint cols, jint rows
) {
    auto* s = reinterpret_cast<HcMoshSession*>(handle);
    if (!s) return;
    {
        std::lock_guard<std::mutex> lk(s->input_mu);
        s->target_cols = cols;
        s->target_rows = rows;
        s->pending_resize = true;
    }
    s->wake();
}

JNIEXPORT void JNICALL
Java_dev_herdr_core_transport_MoshNativeClient_nativeNetworkChanged(
    JNIEnv* /* env */, jclass /* clazz */, jlong handle
) {
    auto* s = reinterpret_cast<HcMoshSession*>(handle);
    if (!s) return;
    s->roam_count.fetch_add(1);
    s->repaint_requested.store(true);
    s->wake();
}

JNIEXPORT jbyteArray JNICALL
Java_dev_herdr_core_transport_MoshNativeClient_nativePollOutput(
    JNIEnv* env, jclass /* clazz */, jlong handle
) {
    auto* s = reinterpret_cast<HcMoshSession*>(handle);
    if (!s) return nullptr;
    std::string out;
    {
        std::lock_guard<std::mutex> lk(s->output_mu);
        if (s->pending_output.empty()) return nullptr;
        out.swap(s->pending_output);
    }
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(out.size()));
    if (arr) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte*>(out.data()));
    }
    return arr;
}

/**
 * out[0] = srttMs, out[1] = lastHeardAgeMs, out[2] = remoteStateNum,
 * out[3] = roamCount, out[4] = pendingStates
 */
JNIEXPORT void JNICALL
Java_dev_herdr_core_transport_MoshNativeClient_nativeGetTelemetry(
    JNIEnv* env, jclass /* clazz */, jlong handle, jlongArray out
) {
    auto* s = reinterpret_cast<HcMoshSession*>(handle);
    if (!s || !out || env->GetArrayLength(out) < 5) return;
    jlong vals[5];
    vals[0] = static_cast<jlong>(s->last_srtt_ms.load());
    vals[1] = static_cast<jlong>(s->last_heard_ms.load());
    vals[2] = static_cast<jlong>(s->remote_state_num.load());
    vals[3] = static_cast<jlong>(s->roam_count.load());
    vals[4] = static_cast<jlong>(s->pending_states.load());
    env->SetLongArrayRegion(out, 0, 5, vals);
}

JNIEXPORT jstring JNICALL
Java_dev_herdr_core_transport_MoshNativeClient_nativeGetLastError(
    JNIEnv* env, jclass /* clazz */, jlong handle
) {
    auto* s = reinterpret_cast<HcMoshSession*>(handle);
    if (!s) return env->NewStringUTF("");
    std::lock_guard<std::mutex> lk(s->output_mu);
    return env->NewStringUTF(s->last_error.c_str());
}

JNIEXPORT void JNICALL
Java_dev_herdr_core_transport_MoshNativeClient_nativeStop(
    JNIEnv* /* env */, jclass /* clazz */, jlong handle
) {
    auto* s = reinterpret_cast<HcMoshSession*>(handle);
    if (!s) return;
    s->running.store(false);
    s->wake();
    if (s->thread_started) {
        ::pthread_join(s->thread, nullptr);
    }
    if (s->wake_pipe[0] >= 0) ::close(s->wake_pipe[0]);
    if (s->wake_pipe[1] >= 0) ::close(s->wake_pipe[1]);
    delete s;
}

} // extern "C"
