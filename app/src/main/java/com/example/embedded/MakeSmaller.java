package com.example.embedded;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.util.Log;
import android.view.WindowManager;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.Locale;

/** After a heavy video is picked, offers to make a lighter copy and selects that copy. */
public final class MakeSmaller {
  private static final String TAG = "MovieLinkShrink";
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static WeakReference<Activity> screen = new WeakReference<>(null);
  private static boolean busy;

  private MakeSmaller() {}

  static void attach(Activity activity) {
    screen = new WeakReference<>(activity);
  }

  /** The lighter copy is the app's own file, so it can be remembered without asking Android. */
  public static boolean isOwnCopy(Uri uri) {
    return "file".equals(uri.getScheme());
  }

  public static void offer(final Uri source) {
    final Activity activity = screen.get();
    if (activity == null || busy || "file".equals(source.getScheme())) return;
    new Thread() {
      @Override
      public void run() {
        final double mbps = bitrate(activity, source);
        if (mbps < 2.8) return; // already light enough
        MAIN.post(new Runnable() {
          @Override
          public void run() {
            ask(source, mbps);
          }
        });
      }
    }.start();
  }

  private static double bitrate(Context context, Uri source) {
    MediaMetadataRetriever info = new MediaMetadataRetriever();
    try (ParcelFileDescriptor file = context.getContentResolver().openFileDescriptor(source, "r")) {
      info.setDataSource(context, source);
      long millis = Long.parseLong(info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
      return millis > 0 ? file.getStatSize() * 8.0 / millis / 1000.0 : 0;
    } catch (Exception e) {
      Log.w(TAG, "Could not measure the video", e);
      return 0;
    } finally {
      try {
        info.release();
      } catch (Exception ignored) {
        // nothing to do
      }
    }
  }

  private static void ask(final Uri source, double mbps) {
    final Activity activity = screen.get();
    if (activity == null || activity.isFinishing() || busy) return;
    new AlertDialog.Builder(activity)
        .setTitle("Make video smaller?")
        .setMessage(String.format(Locale.US,
            "This video needs about %.0f Mbps of upload, so your friend may see buffering.\n\n"
                + "720p: good picture, needs about 2.5 Mbps\n480p: smallest, needs about 1.2 Mbps\n\n"
                + "Long movies can take a long time. Keep this app open and the phone charged.", mbps))
        .setPositiveButton("720p", new DialogInterface.OnClickListener() {
          @Override
          public void onClick(DialogInterface dialog, int which) {
            start(source, 720, 2_000_000);
          }
        })
        .setNeutralButton("480p", new DialogInterface.OnClickListener() {
          @Override
          public void onClick(DialogInterface dialog, int which) {
            start(source, 480, 1_000_000);
          }
        })
        .setNegativeButton("Keep original", null)
        .show();
  }

  private static void start(final Uri source, final int shortSide, final int bitrate) {
    final Activity activity = screen.get();
    if (activity == null || busy) return;
    busy = true;
    final Context app = activity.getApplicationContext();
    final VideoShrinker shrinker = new VideoShrinker();

    final ProgressDialog progress = new ProgressDialog(activity);
    progress.setTitle("Making video smaller");
    progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
    progress.setMax(100);
    progress.setCancelable(false);
    progress.setButton(DialogInterface.BUTTON_NEGATIVE, "Cancel", new DialogInterface.OnClickListener() {
      @Override
      public void onClick(DialogInterface dialog, int which) {
        shrinker.cancelled = true;
      }
    });
    progress.show();
    activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

    new Thread() {
      @Override
      public void run() {
        PowerManager.WakeLock awake = ((PowerManager) app.getSystemService(Context.POWER_SERVICE))
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MovieLink::Shrink");
        awake.acquire(6 * 60 * 60 * 1000L);
        File folder = new File(app.getFilesDir(), "smaller");
        folder.mkdirs();
        // Only one lighter copy is kept, so old ones do not fill the phone.
        File[] old = folder.listFiles();
        if (old != null) for (File f : old) f.delete();
        final File target = new File(folder, "movie-" + System.currentTimeMillis() + ".mp4");
        String problem = null;
        try {
          shrinker.shrink(app, source, target, shortSide, bitrate, new VideoShrinker.Progress() {
            @Override
            public void percent(final int value) {
              MAIN.post(new Runnable() {
                @Override
                public void run() {
                  progress.setProgress(value);
                }
              });
            }
          });
        } catch (InterruptedException cancelled) {
          problem = "";
        } catch (Throwable e) {
          Log.e(TAG, "Making the video smaller failed", e);
          problem = e.getMessage() != null ? e.getMessage() : "This phone could not convert this video.";
        } finally {
          awake.release();
        }
        final String error = problem;
        MAIN.post(new Runnable() {
          @Override
          public void run() {
            busy = false;
            try {
              progress.dismiss();
              activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } catch (RuntimeException ignored) {
              // the screen was closed meanwhile
            }
            if (error == null) {
              select(app, Uri.fromFile(target));
            } else if (!error.isEmpty() && !activity.isFinishing()) {
              new AlertDialog.Builder(activity)
                  .setTitle("Could not make it smaller")
                  .setMessage(error + "\n\nThe original video is still selected.")
                  .setPositiveButton("OK", null)
                  .show();
            }
          }
        });
      }
    }.start();
  }

  private static void select(Context app, Uri copy) {
    try {
      Class<?> type = Class.forName("com.example.repository.StreamingRepository");
      Object companion = type.getField("Companion").get(null);
      Object repository = companion.getClass().getMethod("getInstance", Context.class).invoke(companion, app);
      type.getMethod("selectMovie", Uri.class).invoke(repository, copy);
    } catch (Exception e) {
      Log.e(TAG, "Could not select the smaller copy", e);
    }
  }
}
