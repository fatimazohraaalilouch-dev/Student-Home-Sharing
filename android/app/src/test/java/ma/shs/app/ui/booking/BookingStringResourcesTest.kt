package ma.shs.app.ui.booking

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookingStringResourcesTest {

    private val ownerRequestStrings = setOf(
        "booking_dates_range",
        "booking_status_requested",
        "booking_status_accepted",
        "booking_status_refused",
        "booking_status_cancelled",
        "booking_status_completed",
        "owner_requests_filter_pending",
        "owner_requests_filter_accepted",
        "owner_requests_filter_refused",
        "owner_requests_filter_history",
        "owner_requests_empty_title",
        "owner_requests_empty_body",
        "owner_requests_filter_empty",
        "owner_requests_action_accept",
        "owner_requests_action_refuse",
        "owner_requests_action_view_listings",
        "owner_requests_action_refresh",
        "owner_requests_conflict_title",
        "owner_requests_conflict_generic",
        "owner_requests_conflict_identified",
        "owner_requests_conflict_listing_fallback",
        "owner_requests_price_per_month"
    )

    @Test
    fun `les ressources utilisées par les demandes propriétaire existent en français arabe et anglais`() {
        val locales = listOf("values", "values-ar", "values-en").map { directory ->
            definitions(directory)
        }

        locales.forEach { resources ->
            assertTrue(resources.keys.containsAll(ownerRequestStrings))
        }
    }

    @Test
    fun `les chaînes formatées des demandes propriétaire conservent leurs arguments dans chaque langue`() {
        val french = definitions("values")
        val arabic = definitions("values-ar")
        val english = definitions("values-en")

        ownerRequestStrings.forEach { name ->
            val placeholders = french.getValue(name).formatArguments()
            assertEquals("$name en arabe", placeholders, arabic.getValue(name).formatArguments())
            assertEquals("$name en anglais", placeholders, english.getValue(name).formatArguments())
        }
    }

    private data class ResourceDefinition(
        val value: String,
        val pluralValues: List<String>
    ) {
        fun formatArguments(): List<String> {
            val values = pluralValues.ifEmpty { listOf(value) }
            return values.map(::placeholderSignature).distinct().single()
        }
    }

    private fun definitions(directory: String): Map<String, ResourceDefinition> {
        val file = File("src/main/res/$directory/strings_booking.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val result = linkedMapOf<String, ResourceDefinition>()
        val children = document.documentElement.childNodes
        for (index in 0 until children.length) {
            val node = children.item(index)
            if (node.nodeType != org.w3c.dom.Node.ELEMENT_NODE) continue
            val name = node.attributes.getNamedItem("name").nodeValue
            val pluralValues = if (node.nodeName == "plurals") {
                (0 until node.childNodes.length).mapNotNull { childIndex ->
                    node.childNodes.item(childIndex).takeIf {
                        it.nodeType == org.w3c.dom.Node.ELEMENT_NODE
                    }?.textContent
                }
            } else {
                emptyList()
            }
            result[name] = ResourceDefinition(node.textContent, pluralValues)
        }
        return result
    }

}

private fun placeholderSignature(value: String): List<String> =
    Regex("%(?:\\d+\\$)?[a-zA-Z]").findAll(value).map { it.value }.sorted().toList()