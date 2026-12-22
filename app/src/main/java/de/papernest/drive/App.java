package de.papernest.drive;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.util.Log;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

public class App extends Application {

  @Override
  public void onCreate() {
    super.onCreate();
    installCrashLogger();
    PDFBoxResourceLoader.init(getApplicationContext());
    Store.resetStuckUploads(this);
    Notifier.createChannel(this);
    FristWorker.createChannel(this);
    FristWorker.schedule(this);
    AppLog.i(this, "App gestartet, Version " + BuildConfigHelper.version(this));
    registerActivityLifecycleCallbacks(new LockWatcher(this));
    new Thread(
            () -> {
              Cleanup.run(this);
              FristWorker.check(this);
            })
        .start();
  }

  /** Abstuerze ins Geraeteprotokoll schreiben, dann wie gewohnt beenden. */
  private void installCrashLogger() {
    Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler(
        (thread, ex) -> {
          try {
            AppLog.crash(this, "ABSTURZ in Thread " + thread.getName() + "\n" + Log.getStackTraceString(ex));
          } catch (Throwable ignored) {
            // nie den Absturz-Handler selbst abstuerzen lassen
          }
          if (previous != null) previous.uncaughtException(thread, ex);
        });
  }

  /** Versionsnummer aus dem Paket lesen (ohne BuildConfig). */
  static final class BuildConfigHelper {
    static String version(Application app) {
      try {
        return app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName;
      } catch (Exception e) {
        return "?";
      }
    }
  }

  /** Verbindet die App-Sperre mit allen Bildschirmen. */
  private static final class LockWatcher implements ActivityLifecycleCallbacks {
    private final App app;

    LockWatcher(App app) {
      this.app = app;
    }

    @Override
    public void onActivityCreated(Activity a, Bundle b) {
      AppLock.onCreated(a);
    }

    @Override
    public void onActivityStarted(Activity a) {
      AppLock.onStarted();
    }

    @Override
    public void onActivityResumed(Activity a) {
      AppLock.onResumed(a);
    }

    @Override
    public void onActivityPaused(Activity a) {}

    @Override
    public void onActivityStopped(Activity a) {
      AppLock.onStopped();
    }

    @Override
    public void onActivitySaveInstanceState(Activity a, Bundle b) {}

    @Override
    public void onActivityDestroyed(Activity a) {}
  }
}
