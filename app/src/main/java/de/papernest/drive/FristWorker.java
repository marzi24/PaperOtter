package de.papernest.drive;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.TimeUnit;

/**
 * Prueft einmal am Tag (morgens) die Fristen offener Dokumente und erinnert:
 *
 * <ul>
 *   <li>einige Tage vorher (Einstellung, Standard 3),
 *   <li>am Tag der Frist bzw. wenn sie schon vorbei ist.
 * </ul>
 *
 * In der Erinnerung gibt es den Knopf "Erledigt" (siehe {@link FristReceiver}).
 */
public class FristWorker extends Worker {

  static final String CHANNEL = "fristen";
  private static final String WORK = "fristen";

  public FristWorker(@NonNull Context ctx, @NonNull WorkerParameters params) {
    super(ctx, params);
  }

  /** Taegliche Pruefung einplanen (laeuft etwa um 8 Uhr). */
  public static void schedule(Context ctx) {
    LocalDateTime now = LocalDateTime.now();
    LocalDateTime next = now.toLocalDate().atTime(LocalTime.of(8, 0));
    if (!next.isAfter(now)) next = next.plusDays(1);
    long delay = Duration.between(now, next).toMinutes();
    PeriodicWorkRequest req =
        new PeriodicWorkRequest.Builder(FristWorker.class, 24, TimeUnit.HOURS)
            .setInitialDelay(delay, TimeUnit.MINUTES)
            .build();
    WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req);
  }

  static void createChannel(Context ctx) {
    if (Build.VERSION.SDK_INT < 26) return;
    NotificationChannel ch =
        new NotificationChannel(CHANNEL, "Fristen", NotificationManager.IMPORTANCE_DEFAULT);
    ch.setDescription("Erinnerungen an offene Rechnungen und Fristen");
    ctx.getSystemService(NotificationManager.class).createNotificationChannel(ch);
  }

  @NonNull
  @Override
  public Result doWork() {
    check(getApplicationContext());
    return Result.success();
  }

  /** Auch beim App-Start aufgerufen, damit nichts verpasst wird. */
  static synchronized void check(Context ctx) {
    int before = new Settings(ctx).reminderDays();
    LocalDate today = LocalDate.now();
    for (DocRecord d : Store.all(ctx)) {
      if (!d.hasOpenDue()) continue;
      LocalDate due;
      try {
        due = LocalDate.parse(d.due);
      } catch (Exception e) {
        continue;
      }
      long days = ChronoUnit.DAYS.between(today, due);
      int stage = days <= 0 ? 2 : days <= before ? 1 : 0;
      if (stage == 0 || d.reminded >= stage) continue;
      String when =
          days < 0 ? "seit " + (-days) + (days == -1 ? " Tag" : " Tagen") + " überfällig"
              : days == 0 ? "heute fällig"
              : days == 1 ? "morgen fällig"
              : "fällig in " + days + " Tagen";
      String title = (d.sender.isEmpty() ? d.docType : d.sender) + " – " + when;
      String text =
          d.fileName.replaceFirst("(?i)\\.pdf$", "")
              + (d.amount.isEmpty() ? "" : " · " + d.amount)
              + " · Frist "
              + due.getDayOfMonth() + "." + due.getMonthValue() + "." + due.getYear();
      notify(ctx, d, title, text);
      d.reminded = stage;
      Store.put(ctx, d);
    }
  }

  static int notificationId(String docId) {
    return 1000 + (docId.hashCode() & 0x0fffffff) % 100000;
  }

  private static void notify(Context ctx, DocRecord d, String title, String text) {
    int id = notificationId(d.id);
    Intent open = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    PendingIntent pi =
        PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    Intent done =
        new Intent(ctx, FristReceiver.class).setAction(FristReceiver.ACTION_DONE).putExtra(FristReceiver.EXTRA_ID, d.id);
    PendingIntent piDone =
        PendingIntent.getBroadcast(ctx, id, done, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    Intent later =
        new Intent(ctx, FristReceiver.class).setAction(FristReceiver.ACTION_LATER).putExtra(FristReceiver.EXTRA_ID, d.id);
    PendingIntent piLater =
        PendingIntent.getBroadcast(ctx, id + 1, later, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    NotificationCompat.Builder b =
        new NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_paperotter)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .addAction(0, "Erledigt", piDone)
            .addAction(0, "Morgen erinnern", piLater);
    try {
      NotificationManagerCompat.from(ctx).notify(id, b.build());
    } catch (SecurityException ignored) {
      // keine Erlaubnis fuer Benachrichtigungen
    }
  }
}
