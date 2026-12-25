/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * List/detail time formatting (A11 NotesUtil.buildListTime/buildNoteTime):
 * today/yesterday collapse to bare HH:MM in the list; same-year dates get
 * month-day + time, older ones full date + time. Uses DateUtils.formatDateRange
 * with the same flag combos (1 time / 24 month-date / 20 full date).
 */
package org.smartiscan.notes.model

import android.content.Context
import android.text.format.DateUtils
import java.util.Calendar
import java.util.Formatter
import org.smartiscan.notes.R

object NoteTime {

    private const val FLAGS_TIME = 1 // FORMAT_SHOW_TIME
    private const val FLAGS_MONTH_DATE = 24 // FORMAT_SHOW_DATE | FORMAT_NO_YEAR
    private const val FLAGS_FULL_DATE = 20 // FORMAT_SHOW_DATE | FORMAT_SHOW_YEAR

    fun gapDaysFromNow(t: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = t }
        val now = Calendar.getInstance()
        if (now.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
            now.get(Calendar.MONTH) == cal.get(Calendar.MONTH)
        ) {
            return now.get(Calendar.DAY_OF_MONTH) - cal.get(Calendar.DAY_OF_MONTH)
        }
        val days = (now.timeInMillis - cal.timeInMillis) / 86400000
        var gap = days + 1
        if (java.util.Date(cal.timeInMillis + days * 86400000).day != java.util.Date(now.timeInMillis).day) {
            gap++
        }
        return (gap - 1).toInt()
    }

    private fun fmt(context: Context, t: Long, flags: Int): String {
        return DateUtils.formatDateRange(context, Formatter(), t, t, flags, null).toString()
    }

    fun buildHourMinute(context: Context, t: Long) = fmt(context, t, FLAGS_TIME)
    fun buildMonthDate(context: Context, t: Long) = fmt(context, t, FLAGS_MONTH_DATE)
    fun buildFullDate(context: Context, t: Long) = fmt(context, t, FLAGS_FULL_DATE)

    private fun todayOrYesterday(context: Context, gap: Int): String = when (gap) {
        0 -> context.getString(R.string.today)
        1 -> context.getString(R.string.yesterday)
        else -> ""
    }


    /** A11 buildAgoText: >=7 days "%d天前"; 0/1 今天/昨天; 2..6 月日 (flags 2). Future -> 未来. */
    fun buildAgoText(context: Context, t: Long): String {
        if (t > System.currentTimeMillis()) return context.getString(R.string.future)
        val gap = gapDaysFromNow(t)
        if (gap >= 7) return context.getString(R.string.ago, gap, context.getString(R.string.days))
        if (gap == 0 || gap == 1) return todayOrYesterday(context, gap)
        return fmt(context, t, 2) // month-day, no year, numeric
    }

    /** list card time: today/yesterday -> bare time; same year -> "M月d日 time"; else full date + time. */
    fun buildListTime(context: Context, t: Long): String {
        val gap = gapDaysFromNow(t)
        val time = buildHourMinute(context, t)
        if (gap in 0..1) return time
        val cal = Calendar.getInstance().apply { timeInMillis = t }
        return if (Calendar.getInstance().get(Calendar.YEAR) == cal.get(Calendar.YEAR)) {
            buildMonthDate(context, t) + " " + time
        } else {
            buildFullDate(context, t) + " " + time
        }
    }

    /** detail header time: "today HH:MM" / "yyyy-MM-dd"-ish composite (A11 buildNoteTime). */
    fun buildNoteTime(context: Context, t: Long): String {
        val gap = gapDaysFromNow(t)
        val ago = if (gap == 0 || gap == 1) {
            todayOrYesterday(context, gap)
        } else {
            val cal = Calendar.getInstance().apply { timeInMillis = t }
            val now = Calendar.getInstance()
            if (now.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
                now.get(Calendar.MONTH) == cal.get(Calendar.MONTH)
            ) {
                buildMonthDate(context, t)
            } else {
                android.text.format.DateFormat.getDateFormat(context).format(cal.time)
            }
        }
        return ago + " " + buildHourMinute(context, t)
    }
}
