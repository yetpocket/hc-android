package dev.herdr.core.herdr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.abs

/**
 * Shared "herdr-app" document model synchronized via `doc.get` / `doc.set` in herdr-core.
 * Byte-compatible with herdr-app (desktop) and hctui (terminal UI).
 */
object HerdrDocument {
    const val DOC_NAME: String = "herdr-app"
    const val MAX_DOC_BYTES: Int = 1024 * 1024 // 1 MiB hard core limit

    enum class Axis(val wireName: String) {
        ROW("row"),
        COLUMN("column"),
    }

    sealed class PaneSize {
        data class Weight(val value: Float = 1f) : PaneSize()
        data class Px(val value: Float) : PaneSize()
    }

    data class Pane(
        val id: String,
        val terminal: String,
        val size: PaneSize = PaneSize.Weight(1f),
        val name: String = "",
    )

    sealed class LayoutNode {
        abstract val id: String

        data class Leaf(val pane: Pane) : LayoutNode() {
            override val id: String get() = pane.id
        }

        data class Split(
            override val id: String,
            val axis: Axis,
            val children: List<LayoutNode>,
            val sizes: List<PaneSize>,
        ) : LayoutNode()

        fun allPanes(): List<Pane> = when (this) {
            is Leaf -> listOf(pane)
            is Split -> children.flatMap { it.allPanes() }
        }

        fun findPane(paneId: String): Pane? = when (this) {
            is Leaf -> pane.takeIf { it.id == paneId }
            is Split -> children.firstNotNullOfOrNull { it.findPane(paneId) }
        }

        fun findPaneByTerminal(address: String): Pane? = when (this) {
            is Leaf -> pane.takeIf { it.terminal == address }
            is Split -> children.firstNotNullOfOrNull { it.findPaneByTerminal(address) }
        }

        fun hasTerminal(address: String): Boolean = findPaneByTerminal(address) != null

        fun splitPane(targetPaneId: String, axis: Axis, newPane: Pane, newSplitId: String): LayoutNode = when (this) {
            is Leaf -> {
                if (pane.id == targetPaneId) {
                    Split(
                        id = newSplitId,
                        axis = axis,
                        children = listOf(this, Leaf(newPane)),
                        sizes = listOf(PaneSize.Weight(1f), PaneSize.Weight(1f)),
                    )
                } else {
                    this
                }
            }
            is Split -> {
                val idx = children.indexOfFirst { it is Leaf && it.pane.id == targetPaneId }
                if (idx >= 0 && this.axis == axis) {
                    val updatedChildren = children.toMutableList().apply { add(idx + 1, Leaf(newPane)) }
                    val updatedSizes = sizes.toMutableList().apply { add(idx + 1, PaneSize.Weight(1f)) }
                    copy(children = updatedChildren, sizes = updatedSizes)
                } else {
                    copy(children = children.map { it.splitPane(targetPaneId, axis, newPane, newSplitId) })
                }
            }
        }

        fun removePane(targetPaneId: String): LayoutNode? = when (this) {
            is Leaf -> if (pane.id == targetPaneId) null else this
            is Split -> {
                val nextChildren = mutableListOf<LayoutNode>()
                val nextSizes = mutableListOf<PaneSize>()
                children.forEachIndexed { index, child ->
                    val updated = child.removePane(targetPaneId)
                    if (updated != null) {
                        nextChildren += updated
                        nextSizes += sizes.getOrElse(index) { PaneSize.Weight(1f) }
                    }
                }
                when (nextChildren.size) {
                    0 -> null
                    1 -> nextChildren.first()
                    else -> copy(children = nextChildren, sizes = nextSizes)
                }
            }
        }

        fun renamePane(targetPaneId: String, newName: String): LayoutNode = when (this) {
            is Leaf -> if (pane.id == targetPaneId) Leaf(pane.copy(name = newName)) else this
            is Split -> copy(children = children.map { it.renamePane(targetPaneId, newName) })
        }
    }

    data class DocTab(
        val id: String,
        val name: String,
        val root: JsonElement,
        val rest: Map<String, JsonElement> = emptyMap(),
    )

    data class DocSpace(
        val id: String,
        val name: String,
        val folder: String,
        val tabs: List<DocTab>,
        val rest: Map<String, JsonElement> = emptyMap(),
    )

    data class Document(
        val spaces: List<DocSpace> = emptyList(),
    )

    fun qualify(id: String, machine: String?): String =
        if (machine != null && id.isNotEmpty() && !id.contains('/')) "$machine/$id" else id

    fun localId(id: String, machine: String?): String =
        if (machine != null && id.startsWith("$machine/")) id.removePrefix("$machine/") else id

    fun nodeToJson(node: LayoutNode, machine: String? = null): JsonObject = when (node) {
        is LayoutNode.Leaf -> buildJsonObject {
            put("id", localId(node.pane.id, machine))
            put("type", "block")
            put("content", buildJsonObject {
                put("terminal", localId(node.pane.terminal, machine))
            })
            if (node.pane.name.isNotEmpty()) {
                put("name", node.pane.name)
            }
            putSize(node.pane.size)
        }
        is LayoutNode.Split -> buildJsonObject {
            put("id", localId(node.id, machine))
            put("type", node.axis.wireName)
            put("children", buildJsonArray {
                node.children.forEachIndexed { i, child ->
                    val childObj = nodeToJson(child, machine)
                    val sz = node.sizes.getOrNull(i)
                    if (sz != null && !isDefaultWeight(sz)) {
                        add(JsonObject(childObj + ("size" to sizeToJson(sz))))
                    } else {
                        add(childObj)
                    }
                }
            })
        }
    }

    fun nodeFromJson(element: JsonElement, machine: String? = null): LayoutNode {
        val obj = element as? JsonObject
            ?: return LayoutNode.Leaf(Pane(id = qualify("p1", machine), terminal = ""))
        val id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val type = obj["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val terminal = (obj["content"] as? JsonObject)?.get("terminal")?.jsonPrimitive?.contentOrNull.orEmpty()

        if (terminal.isNotEmpty() || type == "block") {
            return LayoutNode.Leaf(
                Pane(
                    id = qualify(id, machine),
                    terminal = if (terminal.isEmpty()) "" else qualify(terminal, machine),
                    size = sizeFromJson(obj["size"]),
                    name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            )
        }

        val rawChildren = (obj["children"] as? JsonArray)?.filter { isTerminalBearing(it) }.orEmpty()
        val parsedChildren = rawChildren.map { nodeFromJson(it, machine) }
        val parsedSizes = rawChildren.map { child ->
            sizeFromJson((child as? JsonObject)?.get("size"))
        }

        return when (parsedChildren.size) {
            0 -> LayoutNode.Leaf(Pane(id = qualify(id, machine), terminal = "", size = sizeFromJson(obj["size"])))
            1 -> parsedChildren.first()
            else -> LayoutNode.Split(
                id = qualify(id, machine),
                axis = if (type == "column") Axis.COLUMN else Axis.ROW,
                children = parsedChildren,
                sizes = parsedSizes,
            )
        }
    }

    fun isTerminalBearing(element: JsonElement): Boolean {
        val obj = element as? JsonObject ?: return false
        val type = obj["type"]?.jsonPrimitive?.contentOrNull
        if (type == "block") {
            val terminal = (obj["content"] as? JsonObject)?.get("terminal")?.jsonPrimitive?.contentOrNull
            return !terminal.isNullOrEmpty()
        }
        val children = obj["children"] as? JsonArray ?: return false
        return children.any { isTerminalBearing(it) }
    }

    fun parseDocument(element: JsonElement?): Document {
        val obj = element as? JsonObject ?: return Document()
        val spacesArr = obj["spaces"] as? JsonArray ?: return Document()
        val spaces = spacesArr.mapNotNull { spaceEl ->
            val sObj = spaceEl as? JsonObject ?: return@mapNotNull null
            val tabs = (sObj["tabs"] as? JsonArray)?.mapNotNull { tabEl ->
                val tObj = tabEl as? JsonObject ?: return@mapNotNull null
                val knownTabKeys = setOf("id", "name", "root")
                DocTab(
                    id = tObj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    name = tObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    root = tObj["root"] ?: JsonObject(emptyMap()),
                    rest = tObj.filterKeys { it !in knownTabKeys },
                )
            }.orEmpty()
            val knownSpaceKeys = setOf("id", "name", "folder", "tabs")
            DocSpace(
                id = sObj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                name = sObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                folder = sObj["folder"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                tabs = tabs,
                rest = sObj.filterKeys { it !in knownSpaceKeys },
            )
        }
        return Document(spaces)
    }

    fun serializeDocument(doc: Document): JsonObject = buildJsonObject {
        put("spaces", buildJsonArray {
            doc.spaces.forEach { space ->
                add(buildJsonObject {
                    put("id", space.id)
                    put("name", space.name)
                    put("folder", space.folder)
                    put("tabs", buildJsonArray {
                        space.tabs.forEach { tab ->
                            add(buildJsonObject {
                                put("id", tab.id)
                                put("name", tab.name)
                                put("root", tab.root)
                                tab.rest.forEach { (k, v) -> put(k, v) }
                            })
                        }
                    })
                    space.rest.forEach { (k, v) -> put(k, v) }
                })
            }
        })
    }

    fun fitWithinLimit(doc: Document, json: Json = Json): Document {
        if (json.encodeToString(JsonObject.serializer(), serializeDocument(doc)).toByteArray().size <= MAX_DOC_BYTES) {
            return doc
        }
        val pruned = doc.copy(spaces = doc.spaces.filter { s -> s.tabs.any { isTerminalBearing(it.root) } })
        if (json.encodeToString(JsonObject.serializer(), serializeDocument(pruned)).toByteArray().size <= MAX_DOC_BYTES) {
            return pruned
        }
        return pruned.copy(
            spaces = pruned.spaces.map { s ->
                s.copy(rest = emptyMap(), tabs = s.tabs.map { it.copy(rest = emptyMap()) })
            }
        )
    }

    private fun isDefaultWeight(size: PaneSize): Boolean =
        size is PaneSize.Weight && abs(size.value - 1f) < 1e-6f

    private fun sizeToJson(size: PaneSize): JsonObject = when (size) {
        is PaneSize.Weight -> buildJsonObject { put("weight", size.value.toDouble()) }
        is PaneSize.Px -> buildJsonObject { put("px", size.value.toDouble()) }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putSize(size: PaneSize) {
        if (!isDefaultWeight(size)) {
            put("size", sizeToJson(size))
        }
    }

    private fun sizeFromJson(element: JsonElement?): PaneSize {
        val obj = element as? JsonObject ?: return PaneSize.Weight(1f)
        val weight = obj["weight"]?.jsonPrimitive?.doubleOrNull
        if (weight != null) return PaneSize.Weight(weight.toFloat())
        val px = obj["px"]?.jsonPrimitive?.doubleOrNull
        if (px != null) return PaneSize.Px(px.toFloat())
        return PaneSize.Weight(1f)
    }
}
