package shiori.core

object KindlePresets {
    val all: List<KindleModel> = listOf(
        // Recent released models.
        model("kindle-2022", "Kindle (basic) — 2022", "Kindle (basic)", 2022, 6.0, 1072, 1448, tier = SupportTier.EXPECTED),
        model("kindle-2024", "Kindle (basic) — 2024", "Kindle (basic)", 2024, 6.0, 1072, 1448, tier = SupportTier.TESTED),
        model("kindle-aluminum-2026", "Kindle Aluminum — 2026", "Kindle Aluminum", 2026, 6.0, 1072, 1448, tier = SupportTier.EXPERIMENTAL),
        model("paperwhite-2021", "Paperwhite — 2021", "Paperwhite", 2021, 6.8, 1236, 1648),
        model("paperwhite-2024", "Paperwhite — 2024", "Paperwhite", 2024, 7.0, 1264, 1680),
        model("colorsoft-signature-2024", "Colorsoft Signature Edition — 2024", "Colorsoft Signature Edition", 2024, 7.0, 1264, 1680, color = true),
        model("colorsoft-2025", "Colorsoft — 2025", "Colorsoft", 2025, 7.0, 1264, 1680, color = true, tier = SupportTier.EXPERIMENTAL),
        model("scribe-2022", "Scribe — 2022", "Scribe", 2022, 10.2, 1860, 2480),
        model("scribe-2024", "Scribe — 2024", "Scribe", 2024, 10.2, 1860, 2480),
        model("scribe-2025", "Scribe — 2025", "Scribe", 2025, 11.0, 1980, 2640, tier = SupportTier.EXPERIMENTAL),
        model("scribe-no-front-light-2026", "Scribe (no front light) — 2026", "Scribe (no front light)", 2026, 11.0, 1980, 2640, tier = SupportTier.EXPERIMENTAL),
        model("scribe-colorsoft-2025", "Scribe Colorsoft — 2025", "Scribe Colorsoft", 2025, 11.0, 1980, 2640, color = true, tier = SupportTier.EXPERIMENTAL),

        // Older models. Generations listed together in the brief are individual presets here.
        model("kindle-original-2007", "Original Kindle — 2007", "Original Kindle", 2007, 6.0, 600, 800, tier = SupportTier.EXPERIMENTAL),
        model("kindle-2-2009", "Kindle 2 — 2009", "Kindle 2", 2009, 6.0, 600, 800, tier = SupportTier.EXPERIMENTAL),
        model("kindle-keyboard-2010", "Kindle Keyboard — 2010", "Kindle Keyboard", 2010, 6.0, 600, 800, tier = SupportTier.EXPERIMENTAL),
        model("kindle-4-2011", "Kindle 4 — 2011", "Kindle 4", 2011, 6.0, 600, 800, tier = SupportTier.EXPERIMENTAL),
        model("kindle-5-2012", "Kindle 5 — 2012", "Kindle 5", 2012, 6.0, 600, 800, tier = SupportTier.EXPERIMENTAL),
        model("kindle-touch-2011", "Kindle Touch — 2011", "Kindle Touch", 2011, 6.0, 600, 800, tier = SupportTier.EXPERIMENTAL),
        model("kindle-2014", "Kindle (basic) — 2014", "Kindle (basic)", 2014, 6.0, 600, 800, tier = SupportTier.EXPERIMENTAL),
        model("kindle-2016", "Kindle (basic) — 2016", "Kindle (basic)", 2016, 6.0, 600, 800, tier = SupportTier.EXPERIMENTAL),
        model("kindle-2019", "Kindle (basic) — 2019", "Kindle (basic)", 2019, 6.0, 600, 800, tier = SupportTier.EXPERIMENTAL),
        model("paperwhite-1-2012", "Paperwhite — 2012", "Paperwhite", 2012, 6.0, 758, 1024, tier = SupportTier.EXPERIMENTAL),
        model("paperwhite-2-2013", "Paperwhite — 2013", "Paperwhite", 2013, 6.0, 758, 1024, tier = SupportTier.EXPERIMENTAL),
        model("paperwhite-3-2015", "Paperwhite — 2015", "Paperwhite", 2015, 6.0, 1072, 1448, tier = SupportTier.EXPERIMENTAL),
        model("paperwhite-4-2018", "Paperwhite — 2018", "Paperwhite", 2018, 6.0, 1072, 1448, tier = SupportTier.EXPERIMENTAL),
        model("voyage-2014", "Voyage — 2014", "Voyage", 2014, 6.0, 1072, 1448, tier = SupportTier.EXPERIMENTAL),
        model("oasis-2016", "Oasis — 2016", "Oasis", 2016, 6.0, 1072, 1448, tier = SupportTier.EXPERIMENTAL),
        model("oasis-2017", "Oasis — 2017", "Oasis", 2017, 7.0, 1264, 1680, tier = SupportTier.EXPERIMENTAL),
        model("oasis-2019", "Oasis — 2019", "Oasis", 2019, 7.0, 1264, 1680, tier = SupportTier.EXPERIMENTAL),
        model("kindle-dx-2009", "Kindle DX — 2009", "Kindle DX", 2009, 9.7, 824, 1200, tier = SupportTier.EXPERIMENTAL),
        model("kindle-dx-graphite-2010", "Kindle DX Graphite — 2010", "Kindle DX Graphite", 2010, 9.7, 824, 1200, tier = SupportTier.EXPERIMENTAL),

        // Announced 2026 Paperwhite and Colorsoft refreshes (provisional specifications).
        model("paperwhite-2026", "Paperwhite — 2026", "Paperwhite", 2026, 7.0, 1264, 1680, tier = SupportTier.EXPERIMENTAL),
        model("paperwhite-signature-2026", "Paperwhite Signature Edition — 2026", "Paperwhite Signature Edition", 2026, 7.0, 1264, 1680, tier = SupportTier.EXPERIMENTAL),
        model("colorsoft-2026", "Colorsoft — 2026", "Colorsoft", 2026, 7.0, 1264, 1680, color = true, tier = SupportTier.EXPERIMENTAL),
        model("colorsoft-signature-2026", "Colorsoft Signature Edition — 2026", "Colorsoft Signature Edition", 2026, 7.0, 1264, 1680, color = true, tier = SupportTier.EXPERIMENTAL),
    )

    val default: KindleModel = all.first { it.id == "kindle-2024" }

    private fun model(
        id: String,
        displayName: String,
        family: String,
        year: Int,
        screenInches: Double,
        widthPx: Int,
        heightPx: Int,
        color: Boolean = false,
        tier: SupportTier = SupportTier.EXPECTED,
    ) = KindleModel(
        id = id,
        displayName = displayName,
        family = family,
        year = year,
        screenInches = screenInches,
        widthPx = widthPx,
        heightPx = heightPx,
        color = color,
        supportTier = tier,
    )
}
