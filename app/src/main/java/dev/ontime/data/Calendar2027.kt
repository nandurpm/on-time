package dev.ontime.data

internal val retainedCalendar = listOf(
    Holiday("2027-01-01","New Year's Day","புத்தாண்டு வாழ்த்துகள்! 🎉"),
    Holiday("2027-01-15","Pongal","பொங்கல் நல்வாழ்த்துகள்! 🌾"),
    Holiday("2027-01-16","Thiruvalluvar Day","திருவள்ளுவர் தின வாழ்த்துகள்!"),
    Holiday("2027-01-17","Uzhavar Thirunal","உழவர் திருநாள் வாழ்த்துகள்!"),
    Holiday("2027-01-22","Thai Poosam","தைப்பூச நல்வாழ்த்துகள்!"),
    Holiday("2027-01-26","Republic Day","குடியரசு தின நல்வாழ்த்துகள்! 🇮🇳"),
    Holiday("2027-03-26","Good Friday"),
    Holiday("2027-04-01","Annual Closing of Accounts (banks)",enabled=false),
    Holiday("2027-04-07","Telugu New Year's Day","தெலுங்கு புத்தாண்டு வாழ்த்துகள்!"),
    Holiday("2027-04-14","Tamil New Year's Day / Dr. B.R. Ambedkar's Birthday","தமிழ்ப் புத்தாண்டு வாழ்த்துகள்!"),
    Holiday("2027-04-19","Mahaveer Jayanthi"),
    Holiday("2027-05-01","May Day","உழைப்பாளர் தின வாழ்த்துகள்!"),
    Holiday("2027-08-15","Independence Day","சுதந்திர தின நல்வாழ்த்துகள்! 🇮🇳"),
    Holiday("2027-09-04","Vinayakar Chathurthi"),
    Holiday("2027-10-02","Gandhi Jayanthi"),
    Holiday("2027-10-08","Ayutha Pooja","ஆயுத பூஜை வாழ்த்துகள்!"),
    Holiday("2027-10-09","Vijaya Dasami"),
    Holiday("2027-10-28","Deepavali","தீபாவளி நல்வாழ்த்துகள்! 🪔"),
    Holiday("2027-12-25","Christmas","கிறிஸ்துமஸ் வாழ்த்துகள்!")
)

// Tamil Nadu Gazette Extraordinary 721 (2025) and 437 (2026), respectively.
internal val bundledHolidayPacks = mapOf(
    2026 to listOf(
        Holiday("2026-01-01", "New Year's Day"),
        Holiday("2026-01-15", "Pongal"),
        Holiday("2026-01-16", "Thiruvalluvar Day"),
        Holiday("2026-01-17", "Uzhavar Thirunal"),
        Holiday("2026-01-26", "Republic Day"),
        Holiday("2026-02-01", "Thai Poosam"),
        Holiday("2026-03-19", "Telugu New Year's Day"),
        Holiday("2026-03-21", "Ramzan"),
        Holiday("2026-03-31", "Mahaveer Jayanthi"),
        Holiday("2026-04-01", "Annual Closing of Accounts (banks)", enabled = false),
        Holiday("2026-04-03", "Good Friday"),
        Holiday("2026-04-14", "Tamil New Year's Day / Dr. B.R. Ambedkar's Birthday"),
        Holiday("2026-05-01", "May Day"),
        Holiday("2026-05-28", "Bakrid"),
        Holiday("2026-06-26", "Muharram"),
        Holiday("2026-08-15", "Independence Day"),
        Holiday("2026-08-26", "Milad-un-Nabi"),
        Holiday("2026-09-04", "Krishna Jayanthi"),
        Holiday("2026-09-14", "Vinayakar Chathurthi"),
        Holiday("2026-10-02", "Gandhi Jayanthi"),
        Holiday("2026-10-19", "Ayutha Pooja"),
        Holiday("2026-10-20", "Vijaya Dasami"),
        Holiday("2026-11-08", "Deepavali"),
        Holiday("2026-12-25", "Christmas"),
    ),
    2027 to (retainedCalendar.filterNot { it.date == "2027-08-15" } + listOf(
        Holiday("2027-03-10", "Ramzan"),
        Holiday("2027-05-17", "Bakrid"),
        Holiday("2027-06-15", "Muharram"),
        Holiday("2027-08-15", "Independence Day / Milad-un-Nabi", "சுதந்திர தின நல்வாழ்த்துகள்! 🇮🇳"),
        Holiday("2027-08-25", "Krishna Jayanthi"),
    )).sortedBy { it.date },
)

internal fun needsHolidayReview(year: Int, holidays: List<Holiday>): Boolean {
    val known = holidays.mapTo(mutableSetOf()) { it.date }
    val pack = bundledHolidayPacks[year]
    return pack?.any { it.date !in known } ?: known.none { it.startsWith("$year-") }
}
