package fr.opuscule.android.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal enum class FileCreationKind(val label: String, val extension: String) {
    NOTE("Note Markdown", ".md"),
    NOTEBOOK("Carnet", ".json"),
    GRAPH("Graphe d’idées", ".md"),
    ACTORS("Réseau d’acteurs", ".json"),
    QUESTIONNAIRE("Questionnaire", ".json"),
    DEFINITIONS("Définitions", ".json"),
    SPREADSHEET("Tableur Excel", ".xlsx"),
    FOLDER("Dossier", ""),
    ;

    fun name(title: String): String =
        if (title.endsWith(extension, ignoreCase = true)) title else title + extension

    fun initialContent(title: String): String {
        val now = Instant.now().toString()
        fun structured(type: String) = JSONObject().put("philoweek_type", type).put("version", 1)
            .put("id", UUID.randomUUID().toString()).put("title", title).put("description", "")
            .put("tags", JSONArray()).put("created", now).put("modified", now)
        return when (this) {
            NOTE -> "---\ntitle: ${JSONObject.quote(title)}\ntags: []\ncreated: $now\n---\n\n"
            NOTEBOOK -> newNotebook(title).toString()
            GRAPH -> "---\ntitle: ${JSONObject.quote(title)}\ntags: [graphe]\nphiloweek_type: graph\ncreated: $now\n---\n\n" +
                "```philoweek-graph\n{\"version\":1,\"nodes\":[],\"edges\":[]}\n```\n"
            ACTORS -> {
                val year = LocalDate.now().year
                structured("actor_network").put("nodes", JSONArray()).put("edges", JSONArray())
                    .put("settings", JSONObject().put("min_year", year - 10).put("max_year", year).put("default_year", year).put("show_inactive", false))
                    .put("learning", JSONObject().put("progress", JSONObject())).toString()
            }
            QUESTIONNAIRE -> structured("questionnaire").put("source_paths", JSONArray()).put("questions", JSONArray()).toString()
            DEFINITIONS -> structured("definitions").put("definitions", JSONArray()).toString()
            SPREADSHEET -> {
                val sheet = JSONObject().put("id", UUID.randomUUID().toString()).put("name", "Feuille 1")
                    .put("rowCount", 100).put("columnCount", 26).put("frozenRows", 1).put("frozenColumns", 1)
                    .put("columnWidths", JSONObject()).put("rowHeights", JSONObject()).put("cells", JSONObject())
                    .put("merges", JSONArray()).put("filters", JSONObject.NULL).put("conditionalFormats", JSONArray())
                    .put("charts", JSONArray()).put("gridlines", true)
                structured("spreadsheet").put("locale", "fr-FR").put("sheets", JSONArray().put(sheet)).toString()
            }
            FOLDER -> ""
        }
    }
}
