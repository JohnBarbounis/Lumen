package dev.odinportal.lumen.core.store

import android.text.Html
import dev.odinportal.lumen.core.metadata.MetadataHttp
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Selene's Store sources: free public feeds, no account or key. Steam's search, Epic's promotions, GOG's catalog, PC Game
 * Pass and CheapShark's deals, each parsed into [StoreItem]s in the [country]'s prices.
 */
class StoreFeeds(private val http: MetadataHttp, private val country: String, private val zone: ZoneId = ZoneId.systemDefault()) {
    private val currency = StoreCurrencies.codeFor(country)
    private val prices = StorePrices(currency)
    private var gamePassIds: List<String>? = null

    private suspend fun text(url: String, headers: Map<String, String> = emptyMap()): String =
        String(http.get(url, headers, MetadataHttp.MAX_PAGE_BYTES), Charsets.UTF_8)

    // ---------------- Steam ----------------

    /** Steam's lists are its search results, 25 games a page, in the country's prices. */
    suspend fun steamSearch(query: String, page: Int): List<StoreItem> {
        val url = "https://$STEAM_STORE/search/results/?query&infinite=1&category1=998&l=english&cc=$country&count=$STEAM_PAGE&start=${page * STEAM_PAGE}&$query"
        val items = parseSteamSearch(text(url))
        val capsules = steamCapsules(items.map { it.id })
        return items.map { it.copy(image = capsules[it.id] ?: "https://$STEAM_CDN/store_item_assets/steam/apps/${it.id}/header.jpg") }
    }

    fun parseSteamSearch(json: String): List<StoreItem> {
        val html = JSONObject(json).optString("results_html")
        return html.split("<a href=").mapNotNull { block ->
            val id = match(block, "data-ds-appid=\"(\\d+)\"") ?: return@mapNotNull null
            val title = match(block, "<span class=\"title\">(.*?)</span>") ?: return@mapNotNull null
            val discount = match(block, "data-discount=\"(\\d+)\"")?.toIntOrNull() ?: 0
            val final = match(block, "discount_final_price[^\"]*\">([^<]*)<")?.trim()?.takeIf { it.isNotEmpty() }
            val original = match(block, "discount_original_price\">([^<]*)<")?.trim()?.takeIf { it.isNotEmpty() }
            var price = final?.let { prices.tidy(decode(it)) }
            if (price != null && price.contains("free", ignoreCase = true)) price = "Free"
            val (shownPrice, oldPrice) = prices.alike(price, if (discount > 0) original?.let { prices.tidy(decode(it)) } else null)
            val note = if (price == null) {
                match(block, "search_released[^>]*>\\s*([^<]*?)\\s*<")?.takeIf { it.isNotEmpty() }?.let(::decode) ?: "Coming soon"
            } else {
                null
            }
            StoreItem(
                store = "steam",
                storeName = "Steam",
                id = id,
                title = decode(title),
                image = null,
                price = shownPrice,
                oldPrice = oldPrice,
                discount = discount,
                note = note,
                link = "https://$STEAM_STORE/app/$id",
                steamAppId = id,
            )
        }
    }

    /** Steam's picture service: each app's 616 px capsule (their file names carry a hash, so they can't be guessed). */
    suspend fun steamCapsules(ids: List<String>): Map<String, String> {
        if (ids.isEmpty()) return emptyMap()
        val query = """{"ids":[${ids.joinToString(",") { """{"appid":$it}""" }}],"context":{"language":"english","country_code":"$country"},"data_request":{"include_assets":true}}"""
        return runCatching { parseSteamCapsules(text("https://$STEAM_API/IStoreBrowseService/GetItems/v1/?input_json=${encode(query)}")) }.getOrDefault(emptyMap())
    }

    fun parseSteamCapsules(json: String): Map<String, String> {
        val items = JSONObject(json).optJSONObject("response")?.optJSONArray("store_items") ?: return emptyMap()
        val found = HashMap<String, String>()
        items.objects().forEach { item ->
            val id = item.optString("appid").takeIf { it.isNotEmpty() } ?: return@forEach
            val assets = item.optJSONObject("assets") ?: return@forEach
            val format = assets.optString("asset_url_format").takeIf { it.isNotEmpty() } ?: return@forEach
            val capsule = assets.optString("main_capsule").takeIf { it.isNotEmpty() } ?: return@forEach
            found[id] = "https://$STEAM_CDN/store_item_assets/" + format.replace("\${FILENAME}", capsule)
        }
        return found
    }

    // ---------------- Epic ----------------

    /** Epic's promotions: the free games now and next, and the games on sale this week (one request, three lists). */
    suspend fun epic(): EpicLists =
        parseEpic(text("https://$EPIC_HOST/freeGamesPromotions?locale=en-US&country=$country&allowCountries=$country"))

    data class EpicLists(val free: List<StoreItem>, val next: List<StoreItem>, val sale: List<StoreItem>)

    fun parseEpic(json: String): EpicLists {
        val free = ArrayList<StoreItem>()
        val next = ArrayList<StoreItem>()
        val sale = ArrayList<StoreItem>()
        val elements = JSONObject(json).path("data", "Catalog", "searchStore")?.optJSONArray("elements") ?: return EpicLists(free, next, sale)
        elements.objects().forEach { e ->
            val promotions = e.optJSONObject("promotions")
            val now = promotions?.optJSONArray("promotionalOffers").objects()
            val soon = promotions?.optJSONArray("upcomingPromotionalOffers").objects()
            val offer = (now.firstOrNull() ?: soon.firstOrNull())?.optJSONArray("promotionalOffers").objects().firstOrNull() ?: return@forEach
            var slug = e.optString("productSlug")
            e.optJSONObject("catalogNs")?.optJSONArray("mappings").objects().firstOrNull()?.optString("pageSlug")?.takeIf { it.isNotEmpty() }?.let { slug = it }
            if (slug.isEmpty() || slug == "[]" || slug == "null") return@forEach
            var image: String? = null
            e.optJSONArray("keyImages").objects().forEach { k ->
                val type = k.optString("type")
                if (type == "OfferImageWide" || (image == null && type == "Thumbnail")) image = k.optString("url").takeIf { it.isNotEmpty() }
            }
            val percent = offer.optJSONObject("discountSetting")?.optInt("discountPercentage", -1) ?: -1
            val total = e.path("price", "totalPrice")
            val code = total?.optString("currencyCode")?.takeIf { it.isNotEmpty() }
            var original: String? = total?.optJSONObject("fmtPrice")?.optString("originalPrice")
            var discounted: String? = total?.optJSONObject("fmtPrice")?.optString("discountPrice")
            if (code != null && total != null && total.has("originalPrice")) {
                val decimals = total.optJSONObject("currencyInfo")?.optInt("decimals", 2) ?: 2
                val unit = Math.pow(10.0, decimals.toDouble())
                original = prices.money(total.optDouble("originalPrice") / unit, code)
                if (total.has("discountPrice")) discounted = prices.money(total.optDouble("discountPrice") / unit, code)
            } else {
                original = prices.tidy(original)
                discounted = prices.tidy(discounted)
            }
            prices.alike(discounted, original).let { (d, o) -> discounted = d; original = o }
            val end = offer.optString("endDate").let(::day)
            val start = offer.optString("startDate").let(::day)
            val title = e.optString("title")
            val base = StoreItem(
                store = "epic",
                storeName = "Epic Games",
                id = slug,
                title = title,
                image = image,
                link = "https://store.epicgames.com/p/$slug",
                // (some promotions repeat the name as their description)
                about = e.optString("description").trim().takeIf { it.isNotEmpty() && !it.equals(title.trim(), ignoreCase = true) },
            )
            when {
                percent == 0 && now.isNotEmpty() -> free += base.copy(free = true, price = "Free", oldPrice = original, discount = 100, note = end?.let { "Free until $it" })
                percent == 0 -> next += base.copy(price = original, note = start?.let { "Free from $it" })
                now.isNotEmpty() && percent > 0 -> sale += base.copy(price = discounted, oldPrice = original, discount = 100 - percent, note = end?.let { "Sale ends $it" })
            }
        }
        return EpicLists(free, next, sale)
    }

    private fun day(iso: String?): String? = iso?.takeIf { it.isNotEmpty() }?.let {
        runCatching { DAY.format(Instant.parse(it).atZone(zone)) }.getOrNull()
    }

    // ---------------- GOG ----------------

    /** GOG's catalog (prices in dollars outside its own regions). */
    suspend fun gog(query: String, page: Int): List<StoreItem> =
        parseGog(text("https://$GOG_HOST/v1/catalog?limit=30&productType=in:game,pack&locale=en-US&countryCode=$country&currencyCode=$currency&page=${page + 1}&$query"))

    fun parseGog(json: String): List<StoreItem> = JSONObject(json).optJSONArray("products").objects().mapNotNull { p ->
        val slug = p.optString("slug")
        val link = p.optString("storeLink").takeIf { it.startsWith("https://") } ?: "https://www.gog.com/en/game/$slug"
        val priceObject = p.optJSONObject("price")
        val final = priceObject?.optJSONObject("finalMoney")
        val finalCode = final?.optString("currency")?.takeIf { it.isNotEmpty() }
        var price = if (final != null && finalCode != null) prices.money(final.optDouble("amount"), finalCode) else prices.tidy(priceObject?.optString("final"))
        val percent = priceObject?.optString("discount")?.trim('-', '%')?.toIntOrNull() ?: 0
        val oldPrice = if (percent > 0) {
            val based = priceObject?.optJSONObject("baseMoney")
            val code = based?.optString("currency")?.takeIf { it.isNotEmpty() }
            if (based != null && code != null) prices.money(based.optDouble("amount"), code) else prices.tidy(priceObject?.optString("base"))
        } else {
            null
        }
        if (final != null && final.has("amount") && final.optDouble("amount") == 0.0) price = "Free"
        val (shownPrice, shownOld) = prices.alike(price, oldPrice)
        StoreItem(
            store = "gog",
            storeName = "GOG",
            id = p.optString("id").ifEmpty { slug },
            title = p.optString("title").ifEmpty { return@mapNotNull null },
            image = p.optString("coverHorizontal").takeIf { it.startsWith("https://") },
            backdrop = p.optJSONArray("screenshots")?.optString(0)?.takeIf { it.startsWith("https://") }?.replace("{formatter}", "1600"),
            price = shownPrice,
            oldPrice = shownOld,
            discount = percent,
            link = link,
            genres = p.optJSONArray("genres").objects().map { it.optString("name") }.filter { it.isNotEmpty() }.take(3).joinToString(" · ").ifEmpty { null },
            released = gogDay(p.optString("releaseDate").replace('.', '-')),
        )
    }

    /** GOG's product page data: what the catalog doesn't carry (a description, screenshots). */
    data class GogProduct(val about: String?, val released: String?, val shots: List<String>)

    fun parseGogProduct(json: String): GogProduct {
        val root = JSONObject(json)
        val description = root.optJSONObject("description")
        val html = description?.optString("lead")?.takeIf { it.isNotBlank() } ?: description?.optString("full").orEmpty()
        return GogProduct(
            about = gogAbout(html),
            released = gogDay(root.optString("release_date")),
            shots = root.optJSONArray("screenshots").objects()
                .mapNotNull { shot -> shot.optString("image_id").takeIf { it.matches(GOG_IMAGE_ID) }?.let { "https://$GOG_IMAGES/${it}_1600.jpg" } }
                .take(8),
        )
    }

    /** "2016-10-27..." (or the catalog's "2016.10.27") day first as Lumen writes dates: "27 Oct 2016". */
    private fun gogDay(text: String?): String? = text?.takeIf { it.length >= 10 }?.let {
        runCatching { RELEASED.format(java.time.LocalDate.parse(it.substring(0, 10))) }.getOrNull()
    }

    // ---------------- PC Game Pass ----------------

    /** PC Game Pass: Microsoft's list, then its catalog for names, pictures and prices (40 games a page). */
    suspend fun gamePass(page: Int): List<StoreItem> {
        if (page == 0 || gamePassIds == null) {
            gamePassIds = JSONArray(text("https://$GAMEPASS_HOST/sigls/v2?id=$GAMEPASS_LIST&language=en-us&market=$country"))
                .objects().mapNotNull { it.optString("id").takeIf { id -> id.isNotEmpty() } }
        }
        val ids = gamePassIds.orEmpty().drop(page * GAMEPASS_PAGE).take(GAMEPASS_PAGE)
        return ids.chunked(20).flatMap { chunk ->
            parseXboxProducts(text("https://$XBOX_CATALOG/v7.0/products?languages=en-us&market=$country&bigIds=${chunk.joinToString(",")}"))
        }
    }

    fun parseXboxProducts(json: String): List<StoreItem> = JSONObject(json).optJSONArray("Products").objects().mapNotNull { p ->
        val lp = p.optJSONArray("LocalizedProperties").objects().firstOrNull() ?: return@mapNotNull null
        val id = p.optString("ProductId").ifEmpty { return@mapNotNull null }
        var hero: String? = null
        var box: String? = null
        lp.optJSONArray("Images").objects().forEach { img ->
            val purpose = img.optString("ImagePurpose")
            val uri = img.optString("Uri").let { if (it.startsWith("//")) "https:$it" else it }.takeIf { it.startsWith("https://") }
            if (purpose == "TitledHeroArt" && hero == null) hero = uri
            if ((purpose == "SuperHeroArt" || purpose == "BoxArt") && box == null) box = uri
        }
        val availability = p.optJSONArray("DisplaySkuAvailabilities").objects()
            .firstNotNullOfOrNull { it.optJSONArray("Availabilities").objects().firstOrNull() }
        val price = availability?.path("OrderManagementData", "Price")
        var shown: String? = null
        var old: String? = null
        var discount = 0
        if (price != null) {
            val list = price.optDouble("ListPrice", 0.0)
            val msrp = price.optDouble("MSRP", 0.0)
            val code = price.optString("CurrencyCode")
            if (list > 0) shown = prices.money(list, code)
            if (msrp > list && list > 0) {
                old = prices.money(msrp, code)
                discount = Math.round(100 - list * 100 / msrp).toInt()
            }
            prices.alike(shown, old).let { (s, o) -> shown = s; old = o }
        }
        StoreItem(
            store = "xbox",
            storeName = "Xbox",
            id = id,
            title = lp.optString("ProductTitle").ifEmpty { return@mapNotNull null },
            image = (hero ?: box)?.let { "$it?w=960" },
            price = shown,
            oldPrice = old,
            discount = discount,
            note = "Game Pass",
            link = "https://www.xbox.com/games/store/p/$id",
        )
    }

    // ---------------- CheapShark ----------------

    private var dealStores: Map<String, String>? = null

    private suspend fun dealStoreNames(): Map<String, String> = dealStores ?: JSONArray(text("https://$CHEAPSHARK/api/1.0/stores"))
        .objects().associate { it.optString("storeID") to it.optString("storeName") }.also { dealStores = it }

    /** The best deals from the other stores (dollar prices); only games with a sharp wide picture. */
    suspend fun deals(page: Int): List<StoreItem> {
        val names = dealStoreNames()
        val deals = JSONArray(text("https://$CHEAPSHARK/api/1.0/deals?pageSize=60&sortBy=Deal%20Rating&onSale=1&pageNumber=$page"))
        val steamIds = deals.objects().map { it.optString("steamAppID") }.filter { it.isNotEmpty() && it != "0" && it != "null" }.distinct().take(40)
        return parseDeals(deals.toString(), names, steamCapsules(steamIds))
    }

    fun parseDeals(json: String, storeNames: Map<String, String>, capsules: Map<String, String>): List<StoreItem> {
        val seen = HashSet<String>()
        return JSONArray(json).objects().mapNotNull { d ->
            val store = d.optString("storeID")
            if (store in OWN_TABS) return@mapNotNull null
            val game = d.optString("gameID").ifEmpty { return@mapNotNull null }
            if (!seen.add(game)) return@mapNotNull null
            val steam = d.optString("steamAppID").takeIf { it.isNotEmpty() && it != "0" && it != "null" }
            val thumb = d.optString("thumb")
            val capsule = steam?.let { capsules[it] }
                ?: if (thumb.contains("/steam/subs/") && thumb.contains("capsule_231x87")) thumb.replace("capsule_231x87", "capsule_616x353") else null
            if (capsule == null) return@mapNotNull null
            val sale = d.optDouble("salePrice", 0.0)
            val normal = d.optDouble("normalPrice", 0.0)
            val dealId = d.optString("dealID")
            val (price, oldPrice) = prices.alike(if (sale == 0.0) "Free" else prices.money(sale, "USD"), if (normal > sale) prices.money(normal, "USD") else null)
            StoreItem(
                store = "deals",
                storeName = storeNames[store] ?: "Store",
                id = dealId,
                title = d.optString("title").ifEmpty { return@mapNotNull null },
                image = capsule,
                price = price,
                oldPrice = oldPrice,
                discount = if (normal > sale) Math.round(d.optDouble("savings", 0.0)).toInt() else 0,
                link = "https://$CHEAPSHARK/redirect?dealID=${encode(URLDecoder.decode(dealId, "UTF-8"))}",
                steamAppId = steam,
            )
        }
    }

    // ---------------- a game's page ----------------

    /**
     * More about a game: Steam's appdetails, or Microsoft's catalog for Game Pass. Otherwise what the list carried (Epic's
     * description, GOG's genres and date), GOG's product page for its description and screenshots, and as a last resort
     * the short description of the same game on Steam (found by its exact name); null when there's nothing more.
     */
    suspend fun details(item: StoreItem): StoreDetails? {
        val steam = item.steamAppId?.takeIf { it != "0" }
        if (steam != null) return parseSteamDetails(steam, text(steamDetailsUrl(steam)))
        if (item.store == "xbox") return parseXboxDetails(text("https://$XBOX_CATALOG/v7.0/products?languages=en-us&market=$country&bigIds=${item.id}"))
        val gog = if (item.store == "gog" && item.id.isNotEmpty() && item.id.all { it.isDigit() }) {
            parseGogProduct(text("https://$GOG_API/products/${item.id}?expand=description,screenshots&locale=en-US"))
        } else {
            null
        }
        val about = item.about ?: gog?.about ?: steamAbout(item.title)
        val released = item.released ?: gog?.released
        val shots = gog?.shots.orEmpty()
        if (about == null && released == null && item.genres == null && shots.isEmpty()) return null
        return StoreDetails(about = about, released = released, genres = item.genres, score = null, shots = shots)
    }

    private fun steamDetailsUrl(appId: String) = "https://$STEAM_STORE/api/appdetails?l=english&cc=$country&appids=$appId"

    /** The same game's short description on Steam, found through CheapShark by its exact name; null when there's none. */
    private suspend fun steamAbout(title: String): String? {
        val lookup = JSONArray(text("https://$CHEAPSHARK/api/1.0/games?exact=1&limit=1&title=${encode(title)}"))
        val appId = lookup.objects().firstOrNull()?.optString("steamAppID")?.takeIf { it.isNotEmpty() && it != "0" && it != "null" } ?: return null
        return parseSteamDetails(appId, text(steamDetailsUrl(appId)))?.about
    }

    fun parseSteamDetails(appId: String, json: String): StoreDetails? {
        val data = JSONObject(json).optJSONObject(appId)?.optJSONObject("data") ?: return null
        return StoreDetails(
            about = data.optString("short_description").takeIf { it.isNotEmpty() }?.let(::decode),
            released = data.optJSONObject("release_date")?.optString("date")?.takeIf { it.isNotEmpty() },
            genres = data.optJSONArray("genres").objects().map { it.optString("description") }.filter { it.isNotEmpty() }.take(3).joinToString(" · ").ifEmpty { null },
            score = data.optJSONObject("metacritic")?.optInt("score", 0)?.takeIf { it > 0 }?.let { "Metacritic $it" },
            shots = data.optJSONArray("screenshots").objects().mapNotNull { it.optString("path_full").takeIf { s -> s.startsWith("https://") } }.take(8),
        )
    }

    fun parseXboxDetails(json: String): StoreDetails? {
        val lp = JSONObject(json).optJSONArray("Products").objects().firstOrNull()?.optJSONArray("LocalizedProperties").objects().firstOrNull() ?: return null
        var about = lp.optString("ShortDescription").ifEmpty { lp.optString("ProductDescription") }.takeIf { it.isNotEmpty() }
        if (about != null && about.length > 420) about = about.substring(0, 420).trimEnd() + "…"
        return StoreDetails(
            about = about,
            released = null,
            genres = null,
            score = null,
            shots = lp.optJSONArray("Images").objects().filter { it.optString("ImagePurpose") == "Screenshot" }
                .mapNotNull { img -> img.optString("Uri").let { if (it.startsWith("//")) "https:$it" else it }.takeIf { it.startsWith("https://") }?.let { "$it?w=1920" } }
                .take(8),
        )
    }

    /** The cheapest price for [item] in another store than its own; null when there's none. */
    suspend fun elsewhere(item: StoreItem): StoreElsewhere? {
        val names = dealStoreNames()
        val steam = item.steamAppId?.takeIf { it != "0" }
        val lookup = JSONArray(
            if (steam != null) {
                text("https://$CHEAPSHARK/api/1.0/games?steamAppID=$steam")
            } else {
                text("https://$CHEAPSHARK/api/1.0/games?exact=1&limit=1&title=${encode(item.title)}")
            },
        )
        val gameId = lookup.objects().firstOrNull()?.optString("gameID")?.takeIf { it.isNotEmpty() } ?: return null
        val own = when (item.store) {
            "steam" -> "1"
            "gog" -> "7"
            "epic" -> "25"
            else -> null
        }
        val best = JSONObject(text("https://$CHEAPSHARK/api/1.0/games?id=$gameId")).optJSONArray("deals").objects()
            .filter { it.optString("storeID") != own }
            .minByOrNull { it.optDouble("price", Double.MAX_VALUE) } ?: return null
        val store = names[best.optString("storeID")] ?: "another store"
        if (store == item.storeName) return null
        return StoreElsewhere(
            store = store,
            price = prices.money(best.optDouble("price", 0.0), "USD"),
            link = "https://$CHEAPSHARK/redirect?dealID=${encode(URLDecoder.decode(best.optString("dealID"), "UTF-8"))}",
        )
    }

    companion object {
        const val STEAM_STORE = "store.steampowered.com"
        const val STEAM_API = "api.steampowered.com"
        const val STEAM_CDN = "shared.akamai.steamstatic.com"
        const val EPIC_HOST = "store-site-backend-static.ak.epicgames.com"
        const val GOG_HOST = "catalog.gog.com"
        const val GOG_API = "api.gog.com"
        const val GOG_IMAGES = "images.gog-statics.com"
        const val GAMEPASS_HOST = "catalog.gamepass.com"
        const val XBOX_CATALOG = "displaycatalog.mp.microsoft.com"
        const val CHEAPSHARK = "www.cheapshark.com"

        /** The feeds and the hosts their pictures come from. */
        val HOSTS = setOf(
            EPIC_HOST, "cdn1.epicgames.com", "cdn2.unrealengine.com",
            GOG_HOST, GOG_API, GOG_IMAGES,
            GAMEPASS_HOST, XBOX_CATALOG, "store-images.s-microsoft.com",
            CHEAPSHARK,
        )

        private const val STEAM_PAGE = 25
        private const val GAMEPASS_PAGE = 40
        private const val GAMEPASS_LIST = "fdd9e2a7-0fee-49f6-ad69-4354098401ff"

        /** Steam, GOG and Epic have their own tabs. */
        private val OWN_TABS = setOf("1", "7", "25")
        private val DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US)
        private val RELEASED = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)
        private val GOG_IMAGE_ID = Regex("[0-9a-f]{16,128}")

        /** The sharpest wide picture for a big card: Steam's capsules at double size. */
        fun sharp(item: StoreItem): String? {
            val url = item.image ?: return null
            if (url.contains("/capsule_616x353") && url.contains("store_item_assets") && !url.contains("_2x") && !url.contains("/subs/")) {
                val slash = url.lastIndexOf('/')
                val folder = url.substring(0, slash)
                val hashed = folder.substring(folder.lastIndexOf('/') + 1).length >= 32
                val dot = url.indexOf(".jpg", slash)
                if (hashed && dot > 0) return url.substring(0, dot) + "_2x" + url.substring(dot)
            }
            if (item.steamAppId != null && url.endsWith("/header.jpg")) {
                return "https://$STEAM_CDN/store_item_assets/steam/apps/${item.steamAppId}/capsule_616x353.jpg"
            }
            return url
        }
    }
}

private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")

/**
 * A GOG description (its page's HTML) down to a few lines, as Steam's short description reads: the first paragraphs of
 * prose. GOG pages often open with a banner or a note about an add-on, a bundle or another version before the game's own
 * text, set off by a picture or a rule: a part whose first paragraph is such a note is passed over. Pictures, videos,
 * headings and footnotes are never text. Null when the page has no prose at all (some are only pictures).
 */
internal fun gogAbout(html: String): String? {
    if (html.isBlank()) return null
    val cleaned = html.replace(GOG_NOT_TEXT, "<hr>")
    val parts = cleaned.split(GOG_SEPARATOR).map { part ->
        part.split(GOG_PARAGRAPH).map { decode(it).replace(WHITESPACE, " ").trim() }.filter(::isProse)
    }.filter { it.isNotEmpty() }
    val chosen = parts.firstOrNull { !GOG_NOTE.containsMatchIn(it.first()) }
        ?: parts.flatten().filterNot { GOG_NOTE.containsMatchIn(it) }.takeIf { it.isNotEmpty() }
        ?: return null
    val text = StringBuilder()
    for (paragraph in chosen) {
        if (GOG_NOTE.containsMatchIn(paragraph)) break
        if (text.isNotEmpty()) text.append(' ')
        text.append(paragraph)
        if (text.length >= ABOUT_ENOUGH) break
    }
    return clipAbout(text.toString())
}

/** [text] cut to at most [ABOUT_MAX] characters, at the end of a sentence when one is near, else at a word with "…". */
internal fun clipAbout(text: String): String {
    if (text.length <= ABOUT_MAX) return text
    val head = text.substring(0, ABOUT_MAX)
    val sentence = maxOf(head.lastIndexOf(". "), head.lastIndexOf("! "), head.lastIndexOf("? "))
    if (sentence >= ABOUT_MAX / 2) return head.substring(0, sentence + 1)
    return head.substringBeforeLast(' ').trimEnd(',', ';', ':', ' ') + "…"
}

/** A paragraph that reads as text: long enough, a sentence in it, not a footnote. */
private fun isProse(text: String): Boolean =
    text.length >= 60 && !text.startsWith("*") && text.any { it == '.' || it == '!' || it == '?' } && text.count { it.isLetter() } * 2 > text.length

private const val ABOUT_ENOUGH = 160
private const val ABOUT_MAX = 420
private val WHITESPACE = Regex("[\\s\\u00A0]+")
private val GOG_NOT_TEXT = Regex("(?is)<(video|script|style|h[1-6])\\b.*?</\\1\\s*>")
private val GOG_SEPARATOR = Regex("(?i)<hr\\b[^>]*>|<img\\b[^>]*>")
private val GOG_PARAGRAPH = Regex("(?i)</?p\\b[^>]*>|(?:<br\\s*/?>\\s*){2,}|</?(?:ul|ol|li|div|blockquote|table|tr|td)\\b[^>]*>")
private val GOG_NOTE = Regex("(?i)\\b(?:DLC|next-gen|available (?:on|in|for)|extras section|season pass|pre-?order|free update)\\b")

@Suppress("DEPRECATION")
private fun decode(html: String): String = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().trim()

private fun match(text: String, pattern: String): String? = Regex(pattern, RegexOption.DOT_MATCHES_ALL).find(text)?.groupValues?.get(1)

private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONObject.path(vararg keys: String): JSONObject? {
    var current: JSONObject? = this
    for (key in keys) current = current?.optJSONObject(key)
    return current
}
