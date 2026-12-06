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

    class City(val id: String, val ar: String, val en: String, val lat: Double, val lng: Double)

    val cities = listOf(
        City("basatin", "البساتين، القاهرة", "Al-Basatin, Cairo", 29.98, 31.28),
        City("cairo", "القاهرة", "Cairo", 30.04, 31.24),
        City("giza", "الجيزة", "Giza", 30.01, 31.21),
        City("alex", "الإسكندرية", "Alexandria", 31.20, 29.92),
        City("banha", "بنها", "Banha", 30.47, 31.18),
        City("tanta", "طنطا", "Tanta", 30.79, 31.00),
        City("mansoura", "المنصورة", "Mansoura", 31.04, 31.38),
        City("zagazig", "الزقازيق", "Zagazig", 30.59, 31.50),
        City("shebin", "شبين الكوم", "Shebin El-Kom", 30.55, 31.01),
        City("damanhur", "دمنهور", "Damanhur", 31.03, 30.47),
        City("kafr", "كفر الشيخ", "Kafr El-Sheikh", 31.11, 30.94),
        City("damietta", "دمياط", "Damietta", 31.42, 31.81),
        City("portsaid", "بورسعيد", "Port Said", 31.27, 32.30),
        City("ismailia", "الإسماعيلية", "Ismailia", 30.60, 32.27),
        City("suez", "السويس", "Suez", 29.97, 32.55),
        City("fayoum", "الفيوم", "Fayoum", 29.31, 30.84),
        City("benisuef", "بني سويف", "Beni Suef", 29.07, 31.10),
        City("minya", "المنيا", "Minya", 28.11, 30.75),
        City("asyut", "أسيوط", "Asyut", 27.18, 31.19),
        City("sohag", "سوهاج", "Sohag", 26.56, 31.69),
        City("qena", "قنا", "Qena", 26.16, 32.72),
        City("luxor", "الأقصر", "Luxor", 25.69, 32.64),
        City("aswan", "أسوان", "Aswan", 24.09, 32.90),
        City("hurghada", "الغردقة", "Hurghada", 27.26, 33.81),
        City("sharm", "شرم الشيخ", "Sharm El-Sheikh", 27.91, 34.33),
        City("matrouh", "مرسى مطروح", "Marsa Matrouh", 31.35, 27.24),
        City("mecca", "مكة المكرمة", "Makkah", 21.42, 39.83),
        City("medina", "المدينة المنورة", "Madinah", 24.47, 39.61),
        City("riyadh", "الرياض", "Riyadh", 24.71, 46.68)
    )
    private const val DEFAULT_LAT = 29.98 // Al-Basatin, Cairo, until the location or a city is chosen
    private const val DEFAULT_LNG = 31.28
    private var LAT = DEFAULT_LAT
    private var LNG = DEFAULT_LNG
    private var label: String? = null // null = Al-Basatin by default; else a place name
    private var zone: TimeZone = TimeZone.getDefault()

    private fun prefs(ctx: android.content.Context) = ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)

    /** "auto" = follow the phone's location; otherwise the id of a chosen city. */
    fun cityId(ctx: android.content.Context): String = prefs(ctx).getString("cityId", "auto") ?: "auto"
    fun setCity(ctx: android.content.Context, id: String) { prefs(ctx).edit().putString("cityId", id).apply(); load(ctx) }
    fun auto(ctx: android.content.Context) = cityId(ctx) == "auto" || cities.none { it.id == cityId(ctx) }

    /** Loads the chosen city, or the saved phone location (called before any calculation). */
    fun load(ctx: android.content.Context) {
        val s = prefs(ctx)
        val city = if (auto(ctx)) null else cities.first { it.id == cityId(ctx) }
        zone = TimeZone.getDefault()
        when {
            city != null -> { LAT = city.lat; LNG = city.lng; label = Lang.t(city.ar, city.en) }
            s.contains("locLat") -> {
                LAT = s.getFloat("locLat", DEFAULT_LAT.toFloat()).toDouble()
                LNG = s.getFloat("locLng", DEFAULT_LNG.toFloat()).toDouble()
                label = Lang.t("حسب موقعك (%.2f, %.2f)".format(LAT, LNG), "By your location (%.2f, %.2f)".format(LAT, LNG))
            }
            else -> { LAT = DEFAULT_LAT; LNG = DEFAULT_LNG; label = null }
        }
    }

    /** Saves a new phone location. Returns true if the times changed. */
    fun setLocation(ctx: android.content.Context, lat: Double, lng: Double): Boolean {
        if (!auto(ctx)) return false // a chosen city wins
        load(ctx)
        if (hasLocation(ctx) && abs(lat - LAT) < 0.05 && abs(lng - LNG) < 0.05) return false
        prefs(ctx).edit().putFloat("locLat", lat.toFloat()).putFloat("locLng", lng.toFloat()).apply()
        load(ctx)
        return true
    }

    fun hasLocation(ctx: android.content.Context): Boolean = prefs(ctx).contains("locLat")

    /** Forget the saved location: Al-Basatin, Cairo again. */
    fun clearLocation(ctx: android.content.Context) {
        prefs(ctx).edit().remove("locLat").remove("locLng").putString("cityId", "auto").apply()
        load(ctx)
    }

    fun placeName(): String = label ?: Lang.t("البساتين، القاهرة", "Al-Basatin, Cairo")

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
