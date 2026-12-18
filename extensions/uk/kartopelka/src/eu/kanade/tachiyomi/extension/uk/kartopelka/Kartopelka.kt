package eu.kanade.tachiyomi.extension.uk.kartopelka

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.Calendar

/**
 * Картопелька (kartopelka.fun): a Ukrainian community site whose "Комікси" section hosts
 * original and translated comics. Every "випуск" (issue) is a separate post holding one page,
 * so each issue is exposed as one chapter.
 */
@Source
abstract class Kartopelka : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(3)
    }

    // The catalogue is ordered by the most recently updated comic, which is both "popular" and "latest" here.
    override suspend fun getPopularMangaList(page: Int): MangasPage = getCatalogue(page, null)

    override suspend fun getLatestMangaList(page: Int): MangasPage = getCatalogue(page, null)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getCatalogue(page, query.trim().ifEmpty { null })

    private suspend fun getCatalogue(page: Int, query: String?): MangasPage {
        val url = "$baseUrl/comics".toHttpUrl().newBuilder().apply {
            if (query != null) addQueryParameter("query", query)
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("div[id^=publication_]").mapNotNull { card ->
            val link = card.selectFirst(".text-lg a[href*=/comics/]")
                ?: card.selectFirst("a[href*=/comics/]")
                ?: return@mapNotNull null
            SManga.create().apply {
                setUrlWithoutDomain(link.absUrl("href"))
                title = link.text().ifBlank { card.selectFirst("img[alt]")?.attr("alt").orEmpty() }
                thumbnailUrl = card.selectFirst("img")?.absUrl("src")
                description = card.selectFirst(".dont-break-out")?.text()
            }
        }.distinctBy { it.url }

        return MangasPage(mangas, document.hasNextPage())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (!url.host.endsWith("kartopelka.fun")) return null
        val segments = url.pathSegments
        val id = when {
            segments.size >= 2 && segments[0] == "comics" -> segments[1]
            segments.size >= 2 && segments[0] == "publications" -> segments[1]
            else -> return null
        }
        if (id.toIntOrNull() == null) return null
        val stub = SManga.create().apply { this.url = "/comics/$id" }
        return parseDetails(stub, client.get("$baseUrl/comics/$id", Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        // Details and the first page of issues come from the same document.
        val firstPage = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = { if (fetchDetails) parseDetails(manga, firstPage) else manga },
            chapters = { if (fetchChapters) fetchAllChapters(manga, firstPage) else chapters },
        )
    }

    private fun parseDetails(manga: SManga, document: Document): SManga {
        val box = document.selectFirst("div[id^=publication_]") ?: document.body()
        return SManga.create().apply {
            url = manga.url
            title = document.selectFirst("h1")?.text()?.ifBlank { null } ?: manga.title
            thumbnailUrl = box.selectFirst("img")?.absUrl("src") ?: manga.thumbnailUrl
            description = box.selectFirst(".dont-break-out")?.let { element ->
                element.select("br").append("\\n")
                element.text().replace("\\n", "\n").lines().joinToString("\n") { it.trim() }.trim()
            }
            author = box.selectFirst("a[href^=/users/] span")?.text()
                ?.removePrefix("Опубліковано")?.trim()
                ?.ifBlank { null }
            genres = box.select(".badge").eachText().filter { it.isNotBlank() }
            status = SManga.Status.UNKNOWN
            initialized = true
        }
    }

    private suspend fun fetchAllChapters(manga: SManga, firstPage: Document): List<SChapter> {
        val result = mutableListOf<SChapter>()
        var document = firstPage
        var pageNumber = 1
        while (true) {
            result += parseChapters(document)
            if (!document.hasNextPage() || pageNumber >= MAX_CHAPTER_PAGES) break
            pageNumber++
            document = client.get("${getMangaUrl(manga)}?page=$pageNumber", Fetch.DOCUMENT).asJsoup()
        }
        // The site lists issues oldest first; apps expect newest first.
        return result.distinctBy { it.url }.asReversed()
    }

    private fun parseChapters(document: Document): List<SChapter> = document.select("a[href*=/publications/][href*=/posts/]")
        .filter { it.selectFirst("p") != null && !it.attr("href").contains("#") }
        .map { link ->
            val texts = link.select("p").eachText()
            val number = texts.firstOrNull { it.startsWith("#") }?.removePrefix("#")?.trim()?.toFloatOrNull()
            val title = texts.firstOrNull { !it.startsWith("#") && !dateRegex.matches(it.trim()) }
            SChapter.create().apply {
                setUrlWithoutDomain(link.absUrl("href"))
                name = title ?: number?.let { "Випуск ${it.toInt()}" } ?: link.attr("href").substringAfterLast("/")
                chapterNumber = number ?: -1f
                dateUpload = texts.lastOrNull()?.let(::parseDate) ?: 0L
            }
        }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val post = document.selectFirst("div[id^=post_]") ?: document.body()
        return post.select("img.img-fluid")
            .mapNotNull { it.imageUrl() }
            .distinct()
            .mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    private fun Element.imageUrl(): String? = listOf("data-src", "src")
        .map { absUrl(it) }
        .firstOrNull { it.isNotBlank() }

    private fun Document.hasNextPage(): Boolean = selectFirst("a[aria-label=Далі]") != null

    private fun parseDate(text: String): Long {
        val match = dateRegex.matchEntire(text.trim()) ?: return 0L
        val (day, monthName, year) = match.destructured
        val month = months.entries.firstOrNull { monthName.lowercase().startsWith(it.key) }?.value ?: return 0L
        return Calendar.getInstance().apply {
            clear()
            set(year.toInt(), month, day.toInt(), 12, 0)
        }.timeInMillis
    }

    companion object {
        private const val MAX_CHAPTER_PAGES = 200

        // e.g. "19 вер. 2022"
        private val dateRegex = Regex("""(\d{1,2})\s+([\p{L}]+)\.?\s+(\d{4})""")

        private val months = linkedMapOf(
            "січ" to Calendar.JANUARY,
            "лют" to Calendar.FEBRUARY,
            "бер" to Calendar.MARCH,
            "кві" to Calendar.APRIL,
            "тра" to Calendar.MAY,
            "чер" to Calendar.JUNE,
            "лип" to Calendar.JULY,
            "сер" to Calendar.AUGUST,
            "вер" to Calendar.SEPTEMBER,
            "жов" to Calendar.OCTOBER,
            "лис" to Calendar.NOVEMBER,
            "гру" to Calendar.DECEMBER,
        )
    }
}
