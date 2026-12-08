package dev.ontime.device

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal val LUNCH_TIME: LocalTime = LocalTime.of(12, 55)
internal const val LUNCH_GRACE_MINUTES = 15L

/** Lunch is a same-day local notification, gated by a real, saved punch before lunch. */
internal fun lunchReminderInstant(date: LocalDate, zone: ZoneId, punchedInAt: Long?, now: Instant): Instant? {
    val punch = punchedInAt?.let(Instant::ofEpochMilli) ?: return null
    val lunch = date.atTime(LUNCH_TIME).atZone(zone).toInstant()
    return lunch.takeIf {
        now.atZone(zone).toLocalDate() == date && punch.atZone(zone).toLocalDate() == date &&
            punch <= now && punch <= lunch && now < lunch.plus(LUNCH_GRACE_MINUTES, ChronoUnit.MINUTES)
    }
}

internal data class LunchCopy(val title: String, val body: String)

private val tamilLunch = listOf(
    LunchCopy("🍱 மதிய உணவு நேரம்!", "வேலைக்கு ஒரு சின்ன இடைவேளை. நிதானமா சாப்பிடுங்க, தண்ணீர் குடிக்க மறக்காதீங்க! 😊💧"),
    LunchCopy("🍽️ சாப்பிட நேரமாச்சு!", "வேலையைக் கொஞ்சம் ஓரமா வச்சிட்டு, மதிய உணவை ரசிச்சு சாப்பிடுங்க! 😋"),
    LunchCopy("🥗 மதிய உணவு இடைவேளை", "சாப்பாட்டுக்கும் ஓய்வுக்கும் கொஞ்ச நேரம் ஒதுக்குங்க. இனிய மதிய உணவு! 😊"),
    LunchCopy("⏰ மதியம் 12:55!", "இது உங்களுக்கான சின்ன இடைவேளை. சாப்பிட்டு, தண்ணீர் குடிச்சு, புத்துணர்ச்சியோட திரும்புங்க! 🍱💧"),
    LunchCopy("🍛 மதியச் சாப்பாடு ரெடியா?", "அவசரப்படாம சாப்பிடுங்க. மதிய உணவைத் தவிர்க்காதீங்க! 😊"),
    LunchCopy("😌 கொஞ்சம் ஓய்வு, கொஞ்சம் சாப்பாடு!", "காலையிலிருந்து வேலை பார்த்தாச்சு. இப்போ நிதானமா மதிய உணவைச் சாப்பிடுங்க! 🍽️"),
)

internal fun lunchCopy(date: LocalDate): LunchCopy =
    if (date.dayOfWeek == DayOfWeek.SUNDAY) {
        LunchCopy("🍱 Time for lunch!", "Take a short break, enjoy your lunch, and remember to drink some water. 😊💧")
    } else {
        tamilLunch[date.dayOfWeek.value - 1]
    }
