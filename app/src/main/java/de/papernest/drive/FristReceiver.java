package de.papernest.drive;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import androidx.core.app.NotificationManagerCompat;

/** Knoepfe in der Fristen-Erinnerung: "Erledigt" und "Morgen erinnern". */
public class FristReceiver extends BroadcastReceiver {

  static final String ACTION_DONE = "de.papernest.drive.FRIST_ERLEDIGT";
  static final String ACTION_LATER = "de.papernest.drive.FRIST_SPAETER";
  static final String EXTRA_ID = "id";

  @Override
  public void onReceive(Context ctx, Intent intent) {
    String id = intent.getStringExtra(EXTRA_ID);
    if (id == null) return;
    PendingResult pr = goAsync();
    new Thread(
            () -> {
              try {
                DocRecord d = Store.get(ctx, id);
                if (d != null) {
                  if (ACTION_DONE.equals(intent.getAction())) {
                    markDone(ctx, d);
                  } else {
                    // einen Tag spaeter noch einmal: Stufe zuruecksetzen und morgen pruefen lassen
                    d.reminded = Math.max(0, d.reminded - 1);
                    Store.put(ctx, d);
                  }
                }
                NotificationManagerCompat.from(ctx).cancel(FristWorker.notificationId(id));
              } finally {
                pr.finish();
              }
            })
        .start();
  }

  /** Dokument als erledigt markieren und die Metadaten im Archiv nachziehen lassen. */
  static void markDone(Context ctx, DocRecord d) {
    d.state = d.amount.isEmpty() ? DocRecord.STATE_DONE : DocRecord.STATE_PAID;
    if (d.isUploaded()) d.metaDirty = true;
    Store.put(ctx, d);
    AppLog.i(ctx, "Als " + d.state + " markiert: " + d.fileName);
    if (d.metaDirty) UploadWorker.enqueue(ctx);
  }
}
