package dev.odinportal.lumen.core.store

import java.util.Locale

/** One game offered in the Store: what's free, on sale or new in one of the stores (Selene's StoreItem). */
data class StoreItem(
    /** steam, epic, gog, xbox, deals */
    val store: String,
    val storeName: String,
    val id: String,
    val title: String,
    /** A wide picture. */
    val image: String?,
    /** A screen-sized picture when the store has one. */
    val backdrop: String? = null,
    /** Formatted ("₱779.70"); [oldPrice] only when discounted. */
    val price: String? = null,
    val oldPrice: String? = null,
    /** Percent off. */
    val discount: Int = 0,
    /** Free to keep right now. */
    val free: Boolean = false,
    /** "Free until Dec 11", "Free from Dec 11", "Sale ends Dec 11", "Game Pass", "Coming soon". */
    val note: String? = null,
    /** The game's page: Android opens it in the store's app when it has one, else the browser. */
    val link: String,
    val steamAppId: String? = null,
    val owned: Boolean = false,
    /** A few lines about the game when the list itself carries them (Epic's promotions). */
    val about: String? = null,
    /** "Role-playing · Fantasy" and "17 May 2022", when the list carries them (GOG's catalog). */
    val genres: String? = null,
    val released: String? = null,
)

/** More about one game: what its page shows. */
data class StoreDetails(
    val about: String?,
    val released: String?,
    val genres: String?,
    val score: String?,
    val shots: List<String>,
)

/** A finished look for a game's details: what it found, null when there was nothing more. */
data class StoreLookup(val details: StoreDetails?)

/** The cheapest price for a game in another store (CheapShark, dollars). */
data class StoreElsewhere(val store: String, val price: String, val link: String)

/** The games in the library, to mark the store's games you already have. */
data class StoreOwned(val steamIds: Set<String>, val names: Set<String>) {
    fun has(item: StoreItem): Boolean =
        (item.steamAppId != null && item.steamAppId in steamIds) || storeKey(item.title) in names

    companion object {
        val NONE = StoreOwned(emptySet(), emptySet())
    }
}

/** A title as a key: letters and digits, lower case ("Hades II" and "HADES 2"... stay apart, "Hades: II" and "Hades II" don't). */
fun storeKey(title: String): String = buildString { title.lowercase(Locale.ROOT).forEach { if (it.isLetterOrDigit()) append(it) } }

/** The stores price by country: picking a currency picks the country whose prices they show. */
data class StoreCurrency(val code: String, val name: String, val country: String)

object StoreCurrencies {
    val ALL = listOf(
        StoreCurrency("USD", "US dollar", "US"),
        StoreCurrency("EUR", "Euro", "DE"),
        StoreCurrency("GBP", "British pound", "GB"),
        StoreCurrency("PHP", "Philippine peso", "PH"),
        StoreCurrency("JPY", "Japanese yen", "JP"),
        StoreCurrency("CAD", "Canadian dollar", "CA"),
        StoreCurrency("AUD", "Australian dollar", "AU"),
        StoreCurrency("BRL", "Brazilian real", "BR"),
        StoreCurrency("INR", "Indian rupee", "IN"),
        StoreCurrency("KRW", "Korean won", "KR"),
        StoreCurrency("SGD", "Singapore dollar", "SG"),
        StoreCurrency("IDR", "Indonesian rupiah", "ID"),
        StoreCurrency("MYR", "Malaysian ringgit", "MY"),
        StoreCurrency("THB", "Thai baht", "TH"),
        StoreCurrency("MXN", "Mexican peso", "MX"),
        StoreCurrency("SAR", "Saudi riyal", "SA"),
        StoreCurrency("AED", "UAE dirham", "AE"),
        StoreCurrency("QAR", "Qatari riyal", "QA"),
        StoreCurrency("KWD", "Kuwaiti dinar", "KW"),
        StoreCurrency("ILS", "Israeli new shekel", "IL"),
        StoreCurrency("USD", "US dollar, Middle East prices", "EG"),
        StoreCurrency("ZAR", "South African rand", "ZA"),
        StoreCurrency("PLN", "Polish złoty", "PL"),
        StoreCurrency("CHF", "Swiss franc", "CH"),
        StoreCurrency("NOK", "Norwegian krone", "NO"),
        StoreCurrency("UAH", "Ukrainian hryvnia", "UA"),
        StoreCurrency("KZT", "Kazakhstani tenge", "KZ"),
        StoreCurrency("NZD", "New Zealand dollar", "NZ"),
        StoreCurrency("HKD", "Hong Kong dollar", "HK"),
        StoreCurrency("TWD", "New Taiwan dollar", "TW"),
        StoreCurrency("CNY", "Chinese yuan", "CN"),
        StoreCurrency("VND", "Vietnamese dong", "VN"),
        StoreCurrency("CLP", "Chilean peso", "CL"),
        StoreCurrency("COP", "Colombian peso", "CO"),
        StoreCurrency("PEN", "Peruvian sol", "PE"),
    )

    /** The currency a country's prices are in (the listed one, else the country's own, else dollars). */
    fun codeFor(country: String): String =
        ALL.firstOrNull { it.country == country }?.code
            ?: runCatching { java.util.Currency.getInstance(Locale.Builder().setRegion(country).build()).currencyCode }.getOrNull()
            ?: "USD"
}

/** Every price in one shape, whichever store it's from: the symbol, then the amount (Selene's Money and Tidy). */
class StorePrices(private val currencyCode: String) {
    /** [cents] null: without them for a currency without cents, or a round amount from a thousand up ("₱2,599"). */
    fun money(amount: Double, currency: String?, cents: Boolean? = null): String {
        val code = currency.orEmpty()
        val symbol = when {
            code == "USD" && currencyCode != "USD" -> "US$"
            else -> SYMBOLS[code] ?: "$code "
        }
        val withCents = cents ?: !roundAmount(amount, code)
        return symbol + String.format(Locale.US, if (withCents) "%,.2f" else "%,.0f", amount)
    }

    private fun roundAmount(amount: Double, code: String) = amount == Math.floor(amount) && (amount >= 1000 || code in WHOLE)

    /**
     * A price and the price it's down from, written alike: both with cents when either has them ("₱2,599.00" over "₱779.70",
     * not "₱2,599"). Either as it is when it isn't a price in [money]'s shape ("Free").
     */
    fun alike(price: String?, old: String?): Pair<String?, String?> {
        val a = price?.let(::read) ?: return price to old
        val b = old?.let(::read) ?: return price to old
        if (a.second != b.second) return price to old
        val cents = !roundAmount(a.first, a.second) || !roundAmount(b.first, b.second)
        return money(a.first, a.second, cents) to money(b.first, b.second, cents)
    }

    /** A price as a store's page writes it ("57,25 SR", "Rp 123 000", "CDN$ 9.99"), in [money]'s shape; as it is when unreadable. */
    fun tidy(shown: String?): String? {
        if (shown.isNullOrEmpty()) return shown
        val (amount, code) = read(shown) ?: return shown
        return money(amount, code)
    }

    /** The amount and currency code of a price as a store (or [money]) writes it; null when unreadable. */
    private fun read(shown: String): Pair<Double, String>? {
        val match = AMOUNT.find(shown) ?: return null
        var mark = (shown.substring(0, match.range.first) + shown.substring(match.range.last + 1)).trim(' ', '\u00A0', '\u202F', '.', ',')
        if (mark.endsWith("$") && mark.length > 1 && STEAM_MARKS.keys.none { it.equals(mark, ignoreCase = true) }) mark = mark.trimEnd('$')
        var code = STEAM_MARKS.entries.firstOrNull { it.key.equals(mark, ignoreCase = true) }?.value
            ?: StoreCurrencies.ALL.firstOrNull { it.code.equals(mark, ignoreCase = true) }?.code
            ?: return null
        if (mark == "¥" && currencyCode == "CNY") code = "CNY"
        val digits = match.value.replace(Regex("[\\s'\u00A0\u202F]"), "").trimEnd('.', ',')
        val last = maxOf(digits.lastIndexOf('.'), digits.lastIndexOf(','))
        var whole = digits
        var part = ""
        val after = digits.length - last - 1
        if (last >= 0 && after in 1..2) {
            whole = digits.substring(0, last)
            part = digits.substring(last + 1)
        }
        whole = whole.replace(".", "").replace(",", "")
        val amount = (whole + if (part.isNotEmpty()) ".$part" else "").toDoubleOrNull() ?: return null
        return amount to code
    }

    companion object {
        private val AMOUNT = Regex("\\d[\\d\\s.,'\u00A0\u202F]*")
        private val WHOLE = setOf("JPY", "KRW", "IDR", "VND", "CLP", "COP", "TWD", "KZT")
        private val SYMBOLS = mapOf(
            "USD" to "$", "PHP" to "₱", "EUR" to "€", "GBP" to "£", "JPY" to "¥", "INR" to "₹", "KRW" to "₩", "BRL" to "R$",
            "AUD" to "A$", "CAD" to "C$", "SGD" to "S$", "MYR" to "RM ", "IDR" to "Rp ", "THB" to "฿", "VND" to "₫",
            "SAR" to "SR ", "AED" to "AED ", "QAR" to "QR ", "KWD" to "KD ", "ILS" to "₪", "ZAR" to "R ", "PLN" to "zł ", "CHF" to "CHF ",
            "NOK" to "kr ", "UAH" to "₴", "KZT" to "₸", "NZD" to "NZ$", "HKD" to "HK$", "TWD" to "NT$", "CNY" to "¥", "CLP" to "CLP$ ",
            "COP" to "COL$ ", "PEN" to "S/ ", "MXN" to "Mex$",
        )
        private val STEAM_MARKS = linkedMapOf(
            "$" to "USD", "US$" to "USD", "€" to "EUR", "£" to "GBP", "₱" to "PHP", "¥" to "JPY", "CDN$" to "CAD", "C$" to "CAD",
            "A$" to "AUD", "R$" to "BRL", "₹" to "INR", "₩" to "KRW", "S$" to "SGD", "Rp" to "IDR", "RM" to "MYR", "฿" to "THB",
            "Mex$" to "MXN", "SR" to "SAR", "SAR" to "SAR", "AED" to "AED", "QR" to "QAR", "KD" to "KWD", "₪" to "ILS", "R" to "ZAR",
            "zł" to "PLN", "CHF" to "CHF", "kr" to "NOK", "₴" to "UAH", "₸" to "KZT", "NZ$" to "NZD", "HK$" to "HKD", "NT$" to "TWD",
            "₫" to "VND", "CLP$" to "CLP", "COL$" to "COP", "S/." to "PEN", "S/" to "PEN",
        )
    }
}
