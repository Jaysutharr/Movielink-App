package com.example.embedded;

import android.content.Context;
import android.util.Log;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;

/** Runs the movie server (and, through it, cloudflared) that ships inside the APK. */
public final class EmbeddedServer {
  private static final String TAG = "MovieLinkServer";
  private static Process process;

  private EmbeddedServer() {}

  public static synchronized void start(Context context) {
    if (context instanceof android.app.Activity) MakeSmaller.attach((android.app.Activity) context);
    if (isRunning()) return;
    String libs = context.getApplicationInfo().nativeLibraryDir;
    File home = context.getFilesDir();
    try {
      ProcessBuilder builder =
          new ProcessBuilder(
              libs + "/libmlserver.so",
              "-cloudflared", libs + "/libcloudflared.so",
              "-home", home.getAbsolutePath());
      builder.redirectErrorStream(true);
      // The server exits when its stdin closes, which happens when this app process ends.
      process = builder.start();
      drain(process);
    } catch (IOException e) {
      Log.e(TAG, "Could not start the built-in server", e);
    }
  }

  private static boolean isRunning() {
    if (process == null) return false;
    try {
      process.exitValue();
      return false;
    } catch (IllegalThreadStateException stillRunning) {
      return true;
    }
  }

  private static void drain(final Process running) {
    Thread reader =
        new Thread(
            new Runnable() {
              @Override
              public void run() {
                try (BufferedReader out =
                    new BufferedReader(new InputStreamReader(running.getInputStream()))) {
                  String line;
                  while ((line = out.readLine()) != null) Log.i(TAG, line);
                } catch (IOException ignored) {
                  // the process ended
                }
              }
            });
    reader.setDaemon(true);
    reader.start();
  }
}
