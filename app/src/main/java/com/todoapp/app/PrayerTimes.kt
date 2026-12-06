package com.todoapp.app

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * Prayer times for the phone's location (Al-Basatin, Cairo by default), by the Egyptian General Authority of Survey
 * method (Fajr 19.5°, Isha 17.5°, Asr by the standard shadow). Works with no internet.
 */
object PrayerTimes {
    private const val DEFAULT_LAT = 29.98 // Al-Basatin, Cairo, until the phone's location is known
    private const val DEFAULT_LNG = 31.28
    private var LAT = DEFAULT_LAT
    private var LNG = DEFAULT_LNG
    private var custom = false
    private var zone: TimeZone = TimeZone.getDefault()

    /** Loads the saved location (called before any calculation). */
    fun load(ctx: android.content.Context) {
        val s = ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
        custom = s.contains("locLat")
        LAT = if (custom) s.getFloat("locLat", DEFAULT_LAT.toFloat()).toDouble() else DEFAULT_LAT
        LNG = if (custom) s.getFloat("locLng", DEFAULT_LNG.toFloat()).toDouble() else DEFAULT_LNG
        zone = TimeZone.getDefault()
    }

    /** Saves a new location. Returns true if it moved noticeably. */
    fun setLocation(ctx: android.content.Context, lat: Double, lng: Double): Boolean {
        load(ctx)
        if (custom && abs(lat - LAT) < 0.05 && abs(lng - LNG) < 0.05) return false
        ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).edit()
            .putFloat("locLat", lat.toFloat()).putFloat("locLng", lng.toFloat()).apply()
        load(ctx)
        return true
    }

    fun hasLocation(ctx: android.content.Context): Boolean =
        ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).contains("locLat")

    /** Forget the saved location: Al-Basatin, Cairo again. */
    fun clearLocation(ctx: android.content.Context) {
        ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).edit().remove("locLat").remove("locLng").apply()
        load(ctx)
    }

    fun placeName(): String =
        if (custom) Lang.t("حسب موقعك (%.2f, %.2f)".format(LAT, LNG), "By your location (%.2f, %.2f)".format(LAT, LNG))
        else Lang.t("البساتين، القاهرة", "Al-Basatin, Cairo")
    private const val D2R = Math.PI / 180

    /** Minutes of the day: fajr, sunrise, dhuhr, asr, maghrib, isha. */
    fun forDay(day: String): IntArray {
        val cal = Days.calendarOf(day)
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        val tz = zone.getOffset(cal.timeInMillis + 12 * 3_600_000L) / 3_600_000.0
        val jd = julian(y, m, d) - LNG / (15 * 24)

        fun mid(t: Double) = fixHour(12 - sun(jd + t).second)
        fun sunAngle(angle: Double, t: Double, before: Boolean): Double {
            val decl = sun(jd + t).first
            val x = (-sin(angle * D2R) - sin(decl * D2R) * sin(LAT * D2R)) / (cos(decl * D2R) * cos(LAT * D2R))
            val tt = acos(x.coerceIn(-1.0, 1.0)) / D2R / 15
            return if (before) mid(t) - tt else mid(t) + tt
        }
        fun asr(t: Double): Double {
            val decl = sun(jd + t).first
            val angle = -atan(1 / (1 + tan(abs(LAT - decl) * D2R))) / D2R
            return sunAngle(angle, t, false)
        }

        val hours = doubleArrayOf(
            sunAngle(19.5, 5 / 24.0, true),
            sunAngle(0.833, 6 / 24.0, true),
            mid(12 / 24.0) + 1 / 60.0,          // small safety margin, as Egyptian calendars do
            asr(13 / 24.0),
            sunAngle(0.833, 18 / 24.0, false) + 2 / 60.0,
            sunAngle(17.5, 18 / 24.0, false)
        )
        return IntArray(6) { ((hours[it] + tz - LNG / 15) * 60).roundToInt().coerceIn(0, 23 * 60 + 59) }
    }

    private fun fixAngle(a: Double) = a - 360 * floor(a / 360)
    private fun fixHour(a: Double) = a - 24 * floor(a / 24)

    private fun julian(year: Int, month: Int, day: Int): Double {
        var y = year; var m = month
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5
    }

    /** Sun declination and equation of time. */
    private fun sun(jd: Double): Pair<Double, Double> {
        val d = jd - 2451545.0
        val g = fixAngle(357.529 + 0.98560028 * d)
        val q = fixAngle(280.459 + 0.98564736 * d)
        val l = fixAngle(q + 1.915 * sin(g * D2R) + 0.020 * sin(2 * g * D2R))
        val e = 23.439 - 0.00000036 * d
        val ra = atan2(cos(e * D2R) * sin(l * D2R), cos(l * D2R)) / D2R / 15
        val eqt = q / 15 - fixHour(ra)
        val decl = asin(sin(e * D2R) * sin(l * D2R)) / D2R
        return decl to eqt
    }
}
