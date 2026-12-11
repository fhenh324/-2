package ru.raspisanie.widget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.RemoteViews;

import java.util.Calendar;

public class ScheduleWidget extends AppWidgetProvider {

    static final String ACTION_TICK = "ru.raspisanie.widget.TICK";

    private static final int BLUE = 0xFF2F6BFF;
    private static final int DIM = 0xFF5A5A60;
    private static final int LIGHT = 0xFFB4B4BA;

    private static final int[] LINES = {R.id.l0, R.id.l1, R.id.l2, R.id.l3, R.id.l4, R.id.l5, R.id.l6, R.id.l7};

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        render(context, manager, ids);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (ACTION_TICK.equals(action)
                || Intent.ACTION_DATE_CHANGED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            int[] ids = manager.getAppWidgetIds(new ComponentName(context, ScheduleWidget.class));
            render(context, manager, ids);
        } else {
            super.onReceive(context, intent);
        }
    }

    private static void render(Context context, AppWidgetManager manager, int[] ids) {
        if (ids == null || ids.length == 0) {
            return;
        }
        long[] wake = new long[1];
        RemoteViews views = build(context, wake);
        for (int id : ids) {
            manager.updateAppWidget(id, views);
        }
        scheduleNext(context, wake[0]);
    }

    /** Заказываем следующее обновление к ближайшему звонку. */
    private static void scheduleNext(Context context, long atMillis) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        Intent in = new Intent(context, ScheduleWidget.class);
        in.setAction(ACTION_TICK);
        PendingIntent pi = PendingIntent.getBroadcast(
                context, 1, in,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi);
    }

    private static long toMs(String hhmm) {
        int h = Integer.parseInt(hhmm.substring(0, 2));
        int m = Integer.parseInt(hhmm.substring(3, 5));
        return (h * 60L + m) * 60000L;
    }

    private static long startMs(ScheduleData.Day d, ScheduleData.Lesson l) {
        return toMs(d.times[l.bell][0]);
    }

    private static long endMs(ScheduleData.Day d, ScheduleData.Lesson l) {
        return toMs(d.times[l.bell][1]);
    }

    private static String roomFull(String room) {
        if (room.length() > 0 && Character.isDigit(room.charAt(0))) {
            return "каб. " + room;
        }
        return room;
    }

    private static RemoteViews build(Context context, long[] wake) {
        Calendar cal = Calendar.getInstance();
        int dow = cal.get(Calendar.DAY_OF_WEEK);
        int day = (dow == Calendar.SUNDAY) ? -1 : dow - 2;   // 0 = Пн ... -1 = выходной
        if (day >= ScheduleData.DAYS.length) {
            day = -1;
        }
        long nowMs = (((cal.get(Calendar.HOUR_OF_DAY) * 60L) + cal.get(Calendar.MINUTE)) * 60L
                + cal.get(Calendar.SECOND)) * 1000L + cal.get(Calendar.MILLISECOND);

        ScheduleData.Day today = ScheduleData.DAYS[day < 0 ? 0 : day];
        ScheduleData.Lesson[] ls = today.lessons;
        int n = Math.min(ls.length, LINES.length);

        // 0 до начала, 1 идёт урок, 2 перемена, 3 уроки закончились, 4 выходной
        int kind;
        int idx = -1;
        long target = 0;
        if (day < 0) {
            kind = 4;
        } else {
            kind = 3;
            for (int i = 0; i < n; i++) {
                long s = startMs(today, ls[i]);
                long e = endMs(today, ls[i]);
                if (nowMs < s) {
                    kind = (i == 0) ? 0 : 2;
                    idx = i;
                    target = s - nowMs;
                    break;
                }
                if (nowMs < e) {
                    kind = 1;
                    idx = i;
                    target = e - nowMs;
                    break;
                }
            }
        }

        long now = System.currentTimeMillis();
        if (kind <= 2) {
            wake[0] = now + target + 500L;
        } else {
            wake[0] = now + (86400000L - nowMs) + 60000L;   // после полуночи
        }

        RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_schedule);

        String room = "";
        String label;
        String big;
        String nextLabel = "Далее:";
        String nextText;

        if (kind <= 2) {
            ScheduleData.Lesson cur = ls[idx];
            room = roomFull(cur.room);
            big = cur.abbr;
            label = (kind == 1) ? "УРОК " + (cur.bell + 1) : "ДО УРОКА " + (cur.bell + 1);
            if (idx + 1 < n) {
                ScheduleData.Lesson nx = ls[idx + 1];
                nextText = nx.abbr + " (" + nx.room + ")";
            } else {
                nextText = "конец уроков";
            }
            v.setViewVisibility(R.id.ringBox, View.VISIBLE);
            v.setChronometer(R.id.timer, SystemClock.elapsedRealtime() + target, null, true);
            v.setChronometerCountDown(R.id.timer, true);
        } else {
            v.setViewVisibility(R.id.ringBox, View.GONE);
            int tIdx;
            if (kind == 3) {
                label = "УРОКИ ЗАКОНЧИЛИСЬ";
                big = "Свободен";
                tIdx = (day + 1 < ScheduleData.DAYS.length) ? day + 1 : 0;
                nextLabel = (tIdx == day + 1) ? "Завтра:" : ScheduleData.DAYS[tIdx].shortName + ":";
            } else {
                label = "ВЫХОДНОЙ";
                big = "Отдыхаем";
                tIdx = 0;
                nextLabel = ScheduleData.DAYS[0].shortName + ":";
            }
            ScheduleData.Day tomorrow = ScheduleData.DAYS[tIdx];
            ScheduleData.Lesson first = tomorrow.lessons[0];
            nextText = tomorrow.times[first.bell][0] + " " + first.abbr + " (" + first.room + ")";
        }

        v.setTextViewText(R.id.room, room);
        v.setTextViewText(R.id.label, label);
        v.setTextViewText(R.id.big, big);
        v.setTextViewText(R.id.nextLabel, nextLabel);
        v.setTextViewText(R.id.nextText, nextText);

        // Список уроков дня справа
        int hi = (kind <= 2) ? idx : -1;
        for (int i = 0; i < LINES.length; i++) {
            if (i >= n) {
                v.setViewVisibility(LINES[i], View.GONE);
                continue;
            }
            ScheduleData.Lesson l = ls[i];
            String text = (l.bell + 1) + ". " + l.abbr + " (" + l.room + ")";
            boolean past;
            if (kind == 3) {
                past = true;
            } else if (kind == 4) {
                past = false;
            } else {
                past = i < idx;
            }
            CharSequence shown = text;
            int color;
            if (i == hi) {
                SpannableString s = new SpannableString(text);
                s.setSpan(new StyleSpan(Typeface.BOLD), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                shown = s;
                color = BLUE;
            } else if (past) {
                color = DIM;
            } else {
                color = LIGHT;
            }
            v.setViewVisibility(LINES[i], View.VISIBLE);
            v.setTextViewText(LINES[i], shown);
            v.setTextColor(LINES[i], color);
        }
        return v;
    }
}
