package de.papernest.drive;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import com.google.android.material.button.MaterialButton;

/** Kleine Helfer, um Oberflaechen im Code zu bauen (ohne XML-Layouts). */
public final class Ui {

  public static final int GREEN = 0xFF2E6B4F;
  public static final int ORANGE = 0xFFD9893B;
  public static final int RED = 0xFFB3261E;
  public static final int GREY = 0xFF6B6B6B;

  private Ui() {}

  // ---------- Farben passend zu hellem und dunklem Modus ----------

  public static boolean dark(Context c) {
    int mode = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
    return mode == Configuration.UI_MODE_NIGHT_YES;
  }

  /** Akzentfarbe fuer Ueberschriften und "erledigt". */
  public static int accent(Context c) {
    return dark(c) ? 0xFF7CC4A0 : GREEN;
  }

  /** Normale Schrift. */
  public static int primaryText(Context c) {
    return dark(c) ? 0xFFECECEC : 0xFF222222;
  }

  /** Nebeninformationen. */
  public static int secondaryText(Context c) {
    return dark(c) ? 0xFFB0B0B0 : GREY;
  }

  public static int warning(Context c) {
    return dark(c) ? 0xFFF0A65E : ORANGE;
  }

  public static int error(Context c) {
    return dark(c) ? 0xFFF2B8B5 : RED;
  }

  /** Hintergrund der Statuskarte. */
  public static int cardBackground(Context c) {
    return dark(c) ? 0xFF1E2A24 : 0xFFF1EEE6;
  }

  public static int dp(Context c, float v) {
    return Math.round(v * c.getResources().getDisplayMetrics().density);
  }

  public static LinearLayout column(Context c, int paddingDp) {
    LinearLayout l = new LinearLayout(c);
    l.setOrientation(LinearLayout.VERTICAL);
    int p = dp(c, paddingDp);
    l.setPadding(p, p, p, p);
    return l;
  }

  public static LinearLayout row(Context c) {
    LinearLayout l = new LinearLayout(c);
    l.setOrientation(LinearLayout.HORIZONTAL);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  public static TextView text(Context c, String s, float sp) {
    TextView t = new TextView(c);
    t.setText(s);
    t.setTextSize(sp);
    return t;
  }

  public static TextView title(Context c, String s) {
    TextView t = text(c, s, 13);
    t.setTypeface(Typeface.DEFAULT_BOLD);
    t.setAllCaps(true);
    t.setTextColor(accent(c));
    t.setPadding(0, dp(c, 18), 0, dp(c, 6));
    return t;
  }

  public static TextView label(Context c, String s) {
    TextView t = text(c, s, 13);
    t.setTextColor(secondaryText(c));
    t.setPadding(0, dp(c, 10), 0, dp(c, 2));
    return t;
  }

  public static MaterialButton button(Context c, String s, View.OnClickListener l) {
    MaterialButton b = new MaterialButton(c);
    b.setText(s);
    b.setAllCaps(false);
    b.setLetterSpacing(0f);
    b.setOnClickListener(l);
    return b;
  }

  public static MaterialButton outlineButton(Context c, String s, View.OnClickListener l) {
    MaterialButton b =
        new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
    b.setText(s);
    b.setAllCaps(false);
    b.setLetterSpacing(0f);
    b.setOnClickListener(l);
    return b;
  }

  public static EditText edit(Context c, String value, String hint) {
    EditText e = new EditText(c);
    e.setText(value);
    e.setHint(hint);
    e.setSingleLine(true);
    e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    return e;
  }

  /** Langen Text umbrechen statt abschneiden. Enter macht trotzdem keinen Zeilenumbruch. */
  public static void wrap(EditText e, int maxLines) {
    e.setHorizontallyScrolling(false);
    e.setMaxLines(maxLines);
  }

  /** Knopf fuer schmale Leisten: wenig Rand, Beschriftung bleibt in einer Zeile. */
  public static MaterialButton compact(MaterialButton b) {
    int p = dp(b.getContext(), 4);
    b.setPadding(p, b.getPaddingTop(), p, b.getPaddingBottom());
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    b.setMaxLines(1);
    b.setSingleLine(true);
    return b;
  }

  public static Spinner spinner(Context c, String[] items, int selected) {
    Spinner s = new Spinner(c);
    s.setAdapter(spinnerAdapter(c, items));
    if (selected >= 0 && selected < items.length) s.setSelection(selected);
    return s;
  }

  public static ArrayAdapter<String> spinnerAdapter(Context c, String[] items) {
    ArrayAdapter<String> a = new ArrayAdapter<>(c, android.R.layout.simple_spinner_item, items);
    a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    return a;
  }

  /** Abgerundete Karte mit Hintergrundfarbe. */
  public static LinearLayout card(Context c, int color) {
    LinearLayout l = column(c, 14);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(color);
    bg.setCornerRadius(dp(c, 14));
    l.setBackground(bg);
    return l;
  }

  public static LinearLayout.LayoutParams matchWrap() {
    return new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
  }

  public static LinearLayout.LayoutParams weight(float w) {
    LinearLayout.LayoutParams p =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    return p;
  }

  public static LinearLayout.LayoutParams margins(Context c, int top, int bottom) {
    LinearLayout.LayoutParams p = matchWrap();
    p.topMargin = dp(c, top);
    p.bottomMargin = dp(c, bottom);
    return p;
  }

  public static void toast(Context c, String s) {
    Toast.makeText(c, s, Toast.LENGTH_LONG).show();
  }

  /** TextWatcher, der nur "nach Aenderung" braucht. */
  public static TextWatcher onChange(Runnable r) {
    return new TextWatcher() {
      @Override
      public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

      @Override
      public void onTextChanged(CharSequence s, int start, int before, int count) {}

      @Override
      public void afterTextChanged(Editable s) {
        r.run();
      }
    };
  }

  public static void enable(Button b, boolean on) {
    b.setEnabled(on);
    b.setAlpha(on ? 1f : 0.5f);
  }
}
