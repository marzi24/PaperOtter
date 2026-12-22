package de.papernest.drive;

import android.content.Context;
import com.google.android.gms.auth.GoogleAuthUtil;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;

/**
 * Google-Anmeldung mit Zugriff auf das ganze Google Drive.
 *
 * <p>Die Anmeldung selbst (Kontoauswahl, Zustimmung) laeuft im Activity-Code; hier liegt nur die
 * Anfrage und das Holen eines Tokens im Hintergrund.
 */
public final class DriveAuth {

  /** Voller Drive-Zugriff (gewaehlt: "Ganzes Drive"). */
  public static final String SCOPE_DRIVE = "https://www.googleapis.com/auth/drive";

  private DriveAuth() {}

  public static AuthorizationRequest request() {
    return AuthorizationRequest.builder()
        .setRequestedScopes(Collections.singletonList(new Scope(SCOPE_DRIVE)))
        .build();
  }

  /** Startet die Anfrage. Ergebnis hat entweder ein Token oder braucht eine Bestaetigung (UI). */
  public static Task<AuthorizationResult> authorize(Context ctx) {
    return Identity.getAuthorizationClient(ctx).authorize(request());
  }

  /** Thrown, wenn der Nutzer sich erneut anmelden muss (nur in der App moeglich). */
  public static final class NeedsSignInException extends Exception {
    NeedsSignInException() {
      super("Google-Anmeldung erneut nötig");
    }
  }

  /** Holt ein gueltiges Token im Hintergrund. Nicht im UI-Thread aufrufen. */
  public static String tokenBlocking(Context ctx) throws Exception {
    AuthorizationResult r = Tasks.await(authorize(ctx));
    if (r.hasResolution() || r.getAccessToken() == null) throw new NeedsSignInException();
    return r.getAccessToken();
  }

  /** Verwirft ein abgelaufenes Token, damit beim naechsten Mal ein neues geholt wird. */
  public static void invalidate(Context ctx, String token) {
    try {
      GoogleAuthUtil.clearToken(ctx, token);
    } catch (Exception ignored) {
      // nicht kritisch
    }
  }

  /** Entzieht der App den Zugriff (Trennen). Nicht im UI-Thread aufrufen. */
  public static void revoke(Context ctx) {
    try {
      String token = tokenBlocking(ctx);
      HttpURLConnection c =
          (HttpURLConnection)
              new URL("https://oauth2.googleapis.com/revoke?token=" + token).openConnection();
      c.setRequestMethod("POST");
      c.setDoOutput(true);
      c.setFixedLengthStreamingMode(0);
      c.getOutputStream().close();
      c.getResponseCode();
      c.disconnect();
      invalidate(ctx, token);
    } catch (Exception e) {
      AppLog.e(ctx, "Zugriff konnte nicht entzogen werden", e);
    }
  }
}
