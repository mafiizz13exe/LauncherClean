package com.mafiizz.parcelai;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/** Alarme diário local (perto das 9h) que avisa 3 dias antes e no dia do vencimento. */
public class Reminder extends BroadcastReceiver {
    static void schedule(Context c) {
        LocalDateTime next = LocalDate.now().atTime(9, 0);
        if (!next.isAfter(LocalDateTime.now())) next = next.plusDays(1);
        PendingIntent pi = PendingIntent.getBroadcast(c, 1, new Intent(c, Reminder.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pi);
    }

    @Override public void onReceive(Context c, Intent i) {
        schedule(c);
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) return;
        try {
            JSONArray cards = Store.load(c).getJSONArray("cards");
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("venc", "Vencimentos", NotificationManager.IMPORTANCE_HIGH));
            for (int k = 0; k < cards.length(); k++) {
                JSONObject o = cards.getJSONObject(k);
                Fatura.State f = Fatura.of(o, LocalDate.now());
                if (f.value <= 0 || f.due == null) continue;
                long days = ChronoUnit.DAYS.between(LocalDate.now(), f.due);
                if (days != 3 && days != 0) continue;
                PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
                nm.notify(o.getString("id").hashCode(), new Notification.Builder(c, "venc")
                        .setSmallIcon(R.drawable.ic_p)
                        .setContentTitle(days == 0 ? "Fatura vence hoje" : "Fatura vence em 3 dias")
                        .setContentText(o.getString("nome") + ": " + Core.money(f.value, "BRL") + (f.source == Fatura.Source.OPEN ? " (estimada)" : ""))
                        .setVisibility(Notification.VISIBILITY_PRIVATE)
                        .setContentIntent(open).setAutoCancel(true).build());
            }
        } catch (Exception ignored) { }
    }
}
