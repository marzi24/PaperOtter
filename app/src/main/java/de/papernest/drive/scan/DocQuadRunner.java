/*
 * Based on DocQuadRunner from MakeACopy, Copyright 2026 Christian Kierdorf,
 * licensed under the Apache License, Version 2.0 (http://www.apache.org/licenses/LICENSE-2.0).
 *
 * Modified for PaperOtter: simplified singleton, model stored with 16-bit weights
 * (converted with ncnnoptimize from docquadnet256_trained_opset17).
 */
package de.papernest.drive.scan;

import android.content.Context;

/**
 * Fuehrt das Ecken-Modell DocQuadNet-256 mit NCNN aus (wie MakeACopy).
 *
 * <p>Eingabe: ein Bild 256x256, RGB-Werte 0..1, Form [3, 256, 256]. Ausgabe: vier Ecken-Heatmaps
 * [4, 64, 64] ("out0") und eine Dokumentmaske [1, 64, 64] ("out1").
 */
public final class DocQuadRunner implements AutoCloseable {

  public static final int IN_H = 256;
  public static final int IN_W = 256;
  public static final int OUT_H = 64;
  public static final int OUT_W = 64;

  /** Asset-Pfad ohne ".ncnn.param" / ".ncnn.bin". */
  public static final String MODEL_ASSET = "docquad/docquad";

  private static final String[] OUTPUT_NAMES = {"out0", "out1"};

  private static volatile DocQuadRunner instance;
  private static final Object LOCK = new Object();

  private final NcnnNet net;

  private DocQuadRunner(Context context) throws Exception {
    int threads = Math.max(1, Math.min(2, Runtime.getRuntime().availableProcessors()));
    net = NcnnNet.fromAssets(context.getAssets(), MODEL_ASSET, threads);
  }

  /** Laedt das Modell einmal und gibt immer dieselbe Instanz zurueck. */
  public static DocQuadRunner getInstance(Context context) throws Exception {
    if (instance == null) {
      synchronized (LOCK) {
        if (instance == null) {
          instance = new DocQuadRunner(context.getApplicationContext());
        }
      }
    }
    return instance;
  }

  public Outputs run(float[] inputNchw) {
    if (inputNchw == null || inputNchw.length != 3 * IN_H * IN_W) {
      throw new IllegalArgumentException("inputNchw must have length " + (3 * IN_H * IN_W));
    }
    NcnnNet.Tensor[] out = net.run(inputNchw, 3, IN_H, IN_W, OUTPUT_NAMES);
    return new Outputs(toNchw(out[1], 1), toNchw(out[0], 4));
  }

  private static float[][][][] toNchw(NcnnNet.Tensor t, int channels) {
    if (t.channels() != channels || t.height() != OUT_H || t.width() != OUT_W) {
      throw new IllegalStateException("Unerwartete Ausgabegroesse");
    }
    float[][][][] out = new float[1][channels][OUT_H][OUT_W];
    float[] data = t.data();
    int pos = 0;
    for (int c = 0; c < channels; c++) {
      for (int y = 0; y < OUT_H; y++) {
        System.arraycopy(data, pos, out[0][c][y], 0, OUT_W);
        pos += OUT_W;
      }
    }
    return out;
  }

  @Override
  public void close() {
    net.close();
  }

  /**
   * Rohausgaben des Modells.
   *
   * @param maskLogits [1][1][64][64]
   * @param cornerHeatmaps [1][4][64][64]
   */
  public record Outputs(float[][][][] maskLogits, float[][][][] cornerHeatmaps) {}
}
