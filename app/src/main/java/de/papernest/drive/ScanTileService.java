package de.papernest.drive;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Kachel im Schnellzugriff (Benachrichtigungsfeld): ein Tipp oeffnet direkt die Kamera. */
public class ScanTileService extends TileService {

  @Override
  public void onStartListening() {
    Tile t = getQsTile();
    if (t != null) {
      t.setState(Tile.STATE_INACTIVE);
      t.updateTile();
    }
  }

  @SuppressLint("StartActivityAndCollapseDeprecated")
  @Override
  public void onClick() {
    Intent i =
        new Intent(this, MainActivity.class)
            .setAction(MainActivity.ACTION_SCAN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    if (Build.VERSION.SDK_INT >= 34) {
      PendingIntent pi =
          PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      startActivityAndCollapse(pi);
    } else {
      startActivityAndCollapse(i);
    }
  }
}
