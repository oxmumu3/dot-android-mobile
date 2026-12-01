package ai.finvo.dot.mobile.system

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.TimeZone

class AndroidCalendarSyncManager(private val context: Context) {
    fun hasReadPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun hasWritePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    suspend fun fetchSevenDayEvents(): List<JsonObject> = withContext(Dispatchers.IO) {
        if (!hasReadPermission()) return@withContext emptyList()
        val zone = ZoneId.systemDefault()
        val startMs = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = LocalDate.now(zone).plusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()

        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, startMs)
        ContentUris.appendId(uriBuilder, endMs)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME
        )

        val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        val results = mutableListOf<JsonObject>()
        runCatching {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CalendarContract.Instances.EVENT_ID)
                val titleIdx = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                val beginIdx = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndex(CalendarContract.Instances.END)
                val allDayIdx = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)
                val locIdx = cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
                val descIdx = cursor.getColumnIndex(CalendarContract.Instances.DESCRIPTION)
                val calNameIdx = cursor.getColumnIndex(CalendarContract.Instances.CALENDAR_DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    val title = if (titleIdx >= 0) cursor.getString(titleIdx)?.trim().orEmpty() else ""
                    if (title.isEmpty()) continue
                    val eventId = if (idIdx >= 0) cursor.getLong(idIdx) else 0L
                    val begin = if (beginIdx >= 0) cursor.getLong(beginIdx) else 0L
                    val end = if (endIdx >= 0) cursor.getLong(endIdx) else begin + 3600_000L
                    val allDay = if (allDayIdx >= 0) cursor.getInt(allDayIdx) == 1 else false
                    val location = if (locIdx >= 0) cursor.getString(locIdx)?.trim().orEmpty() else ""
                    val notes = if (descIdx >= 0) cursor.getString(descIdx)?.trim().orEmpty() else ""
                    val calName = if (calNameIdx >= 0) cursor.getString(calNameIdx)?.trim().orEmpty() else ""

                    val isBirthday = allDay && (
                        title.contains("生日") ||
                            title.contains("birthday", ignoreCase = true) ||
                            calName.contains("生日") ||
                            calName.contains("birthday", ignoreCase = true)
                        )
                    val timeLabel = if (allDay) {
                        "全天"
                    } else {
                        Instant.ofEpochMilli(begin).atZone(zone).format(timeFormatter)
                    }
                    val category = when {
                        isBirthday -> "birthday"
                        allDay -> "life"
                        else -> "work"
                    }
                    results.add(buildJsonObject {
                        put("id", "android-cal-$eventId-$begin")
                        put("title", title)
                        put("timeLabel", timeLabel)
                        put("startTimestamp", begin.toDouble())
                        put("endTimestamp", end.toDouble())
                        put("isAllDay", allDay)
                        put("isAllDayBirthday", isBirthday)
                        put("iconCategory", category)
                        if (location.isNotEmpty()) put("location", location)
                        if (notes.isNotEmpty()) put("notes", notes)
                    })
                }
            }
        }
        results
    }

    suspend fun createCalendarEvent(
        title: String,
        startIso: String?,
        endIso: String?,
        notes: String?,
        location: String?
    ): String = withContext(Dispatchers.IO) {
        if (!hasWritePermission()) {
            throw IllegalStateException("请先在「连接」页授权写入手机日历权限")
        }
        val startMs = startIso?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: (System.currentTimeMillis() + 3600_000L)
        val endMs = endIso?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?.takeIf { it > startMs }
            ?: (startMs + 3600_000L)

        val calId = findPrimaryWritableCalendarId()
            ?: throw IllegalStateException("未找到可用的本机可写日历账户")

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DTSTART, startMs)
            put(CalendarContract.Events.DTEND, endMs)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            if (!notes.isNullOrBlank()) put(CalendarContract.Events.DESCRIPTION, notes)
            if (!location.isNullOrBlank()) put(CalendarContract.Events.EVENT_LOCATION, location)
        }
        val inserted = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            ?: throw IllegalStateException("未能写入系统日历")
        "已写入手机系统日历「$title」（${inserted.lastPathSegment}）"
    }

    private fun findPrimaryWritableCalendarId(): Long? {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL
        )
        val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
        val selectionArgs = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${CalendarContract.Calendars.IS_PRIMARY} DESC"
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getLong(0)
            }
        }
        return null
    }
}
