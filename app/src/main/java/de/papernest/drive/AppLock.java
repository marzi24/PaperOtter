package de.papernest.drive;

import android.app.Activity;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

/**
 * App-Sperre: Beim Oeffnen (und nach mehr als 30 Sekunden im Hintergrund) fragt die App nach
 * Fingerabdruck, Gesicht oder Displaysperre (PIN/Muster). Solange gesperrt ist, verdeckt ein
 * Vorhang den Inhalt; in der Liste der letzten Apps ist der Inhalt ausgeblendet.
 */
public final class AppLock {

  private static final long GRACE_MS = 30_000;
  private static final int AUTHENTICATORS =
      BiometricManager.Authenticators.BIOMETRIC_WEAK
          | BiometricManager.Authenticators.DEVICE_CREDENTIAL;

  private static int started;
  private static long backgroundSince = -1;
  private static boolean unlocked;
  private static boolean prompting;

  private AppLock() {}

  /** Kann das Geraet die Sperre ueberhaupt (Fingerabdruck oder Displaysperre eingerichtet)? */
  public static boolean available(Activity a) {
    return BiometricManager.from(a).canAuthenticate(AUTHENTICATORS)
        == BiometricManager.BIOMETRIC_SUCCESS;
  }

  static void onCreated(Activity a) {
    if (new Settings(a).appLock()) {
      a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
  }

  static void onStarted() {
    started++;
  }

  static void onStopped() {
    started = Math.max(0, started - 1);
    if (started == 0) backgroundSince = SystemClock.elapsedRealtime();
  }

  static void onResumed(Activity a) {
    if (!new Settings(a).appLock()) return;
    if (unlocked
        && (backgroundSince < 0 || SystemClock.elapsedRealtime() - backgroundSince < GRACE_MS)) {
      backgroundSince = -1;
      return;
    }
    unlocked = false;
    if (!(a instanceof FragmentActivity) || prompting) return;
    if (!available(a)) {
      // Sperre eingeschaltet, aber keine Displaysperre mehr: nicht aussperren
      unlocked = true;
      return;
    }
    showCurtain(a);
    prompt((FragmentActivity) a);
  }

  /** Nach dem Einschalten in den Einstellungen: aktuelle Sitzung gilt als entsperrt. */
  public static void markUnlocked() {
    unlocked = true;
    backgroundSince = -1;
  }

  private static void prompt(FragmentActivity a) {
    prompting = true;
    BiometricPrompt bp =
        new BiometricPrompt(
            a,
            ContextCompat.getMainExecutor(a),
            new BiometricPrompt.AuthenticationCallback() {
              @Override
              public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                prompting = false;
                unlocked = true;
                backgroundSince = -1;
                removeCurtain(a);
              }

              @Override
              public void onAuthenticationError(int code, CharSequence msg) {
                prompting = false;
                // Abgebrochen: App schliessen, damit niemand ohne Entsperren hineinsieht
                a.finishAffinity();
              }
            });
    BiometricPrompt.PromptInfo info =
        new BiometricPrompt.PromptInfo.Builder()
            .setTitle("PaperOtter entsperren")
            .setSubtitle("Deine Dokumente sind geschützt")
            .setAllowedAuthenticators(AUTHENTICATORS)
            .build();
    bp.authenticate(info);
  }

  private static final String CURTAIN_TAG = "papernest-lock";

  private static void showCurtain(Activity a) {
    ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
    if (decor.findViewWithTag(CURTAIN_TAG) != null) return;
    FrameLayout curtain = new FrameLayout(a);
    curtain.setTag(CURTAIN_TAG);
    curtain.setBackgroundColor(0xFF111111);
    curtain.setClickable(true);
    TextView t = new TextView(a);
    t.setText("🔒  PaperOtter ist gesperrt");
    t.setTextColor(0xFFFFFFFF);
    t.setTextSize(18);
    curtain.addView(t, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
    decor.addView(curtain, new ViewGroup.LayoutParams(-1, -1));
  }

  private static void removeCurtain(Activity a) {
    ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
    android.view.View v = decor.findViewWithTag(CURTAIN_TAG);
    if (v != null) decor.removeView(v);
  }
}
