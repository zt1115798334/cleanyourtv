package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Displays and rotates a theme's local wallpaper images while Home is visible. */
final class WallpaperPlayer {
    private final Context appContext;
    private final FrameLayout root;
    private final ImageView image;
    private final int backgroundColor;
    private final List<File> files;
    /** Theme images remain available as a visual fallback while LAN images are fetched. */
    private final List<File> themeFiles;
    private final boolean lanConfigured;
    /** Hold the current frame until a replacement LAN image has decoded successfully. */
    private boolean awaitingLanImage;
    private final File lanCacheDir;
    private final boolean themeWallpaperEnabled;
    private boolean imageAdded;
    private final long interval;
    private final String order;
    private final SharedPreferences preferences;
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final int width;
    /** config wallpaper_true_color: ARGB_8888 instead of RGB_565. */
    private final Bitmap.Config bitmapConfig;
    private final int height;
    /** wallpaper_dim as an ARGB black, painted into each picture once instead of a full-screen shade view. */
    private final int dimColor;
    /** The picture on screen, released once the next one has been drawn. */
    private Bitmap current;
    private boolean active;
    private boolean closed;
    private boolean loading;
    private File preloadedNext;
    private String displayed = "";
    /** wallpaper_captions: the shown picture's name from wallpapers/captions.txt; null when off or there are none. */
    private final TextView caption;
    private final Map<String, String> names;
    /** The grid is scrolled away from the dock, so the caption is faded out (scrolledAway). */
    private boolean captionAway;
    /** wallpaper_moods: the collection's groups by time of day; empty rotates through all of it. */
    private final Map<String, Set<String>> moods;
    /** config.xml latitude and longitude for the sun's times, and today's {sunrise, sunset} once worked out. */
    private final String latitude, longitude;
    private LocalDate sunDay;
    private int[] sun;

    WallpaperPlayer(Context context, FrameLayout root, Config config) {
        appContext = context.getApplicationContext();
        this.root = root;
        backgroundColor = config.backgroundColor;
        themeFiles = new ArrayList<>(config.wallpapers);
        files = new ArrayList<>(config.wallpaperEnabled ? themeFiles : Collections.emptyList());
        themeWallpaperEnabled = config.wallpaperEnabled;
        lanCacheDir = new File(context.getFilesDir(), "lan-wallpapers");
        files.addAll(LanWallpaperSync.rotationFiles(context));
        lanConfigured = !context.getSharedPreferences(LanWallpaperSync.PREFS, Context.MODE_PRIVATE)
                .getString(LanWallpaperSync.URL_KEY, "").trim().isEmpty()
                || files.stream().anyMatch(this::isLanWallpaper);
        awaitingLanImage = lanConfigured;
        interval = Math.max(1, context.getSharedPreferences(LanWallpaperSync.PREFS, Context.MODE_PRIVATE)
                .getInt(LanWallpaperSync.ROTATION_KEY, config.wallpaperRotationMinutes)) * 60_000L;
        bitmapConfig = config.wallpaperTrueColor ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        // The dim is painted into the picture (decode), so no full-screen shade layer is drawn on every frame.
        dimColor = config.wallpaperDim > 0 ? (config.wallpaperDim * 255 / 100) << 24 : 0;
        order = config.wallpaperOrder;
        preferences = context.getSharedPreferences("wallpaper_rotation", Context.MODE_PRIVATE);
        moods = config.wallpaperMoods;
        latitude = moods.isEmpty() ? "" : context.getString(R.string.latitude);
        longitude = moods.isEmpty() ? "" : context.getString(R.string.longitude);
        // Playback state belongs to one collection. Changing the collection starts from its first
        // picture instead of resuming a filename that belonged to the previous one.
        String collection = collectionKey(files);
        if (!collection.equals(preferences.getString("collection", ""))) {
            preferences.edit().putString("collection", collection)
                    .remove("image").remove("changed").apply();
        }
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        width = metrics.widthPixels;
        height = metrics.heightPixels;
        image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        names = config.wallpaperCaptions && config.wallpaperEnabled && !files.isEmpty()
                ? WallpaperCaptions.read(files.get(0).getParentFile()) : Collections.emptyMap();
        caption = names.isEmpty() ? null : makeCaption(context, root);
        if (config.wallpaperEnabled || lanConfigured) {
            addImageView();
            if (!files.isEmpty()) showFirst();
        }
    }

    /**
     * The picture Home opens with is decoded right here, on the main thread, as the single wallpaper always was:
     * Home's first frame already has it instead of drawing the plain colour and the picture popping in later.
     * Only the later changes of a rotation decode in the background.
     */
    private void showFirst() {
        String previous = preferences.getString("image", "");
        if (lanConfigured) {
            // The manifest can contain remote handles that are not on disk yet. Only attempt an
            // already-present local LAN file here; never wait for a network download before Home draws.
            List<File> cached = new ArrayList<>();
            for (File file : files) {
                if (isLanWallpaper(file) && file.isFile() && file.length() > 0) cached.add(file);
            }
            File cachedFirst = WallpaperRotation.find(cached, previous);
            if (cachedFirst == null) cachedFirst = WallpaperRotation.pick(cached, previous, order, random);
            File startupCandidate = WallpaperFallbackPolicy.startupCandidate(
                    cachedFirst == null ? Collections.emptyList() : Collections.singletonList(cachedFirst), themeFiles);
            if (startupCandidate != null && isLanWallpaper(startupCandidate)) {
                Bitmap bitmap = decode(startupCandidate, false);
                if (bitmap != null) {
                    showStartupImage(startupCandidate, bitmap, previous);
                    awaitingLanImage = false;
                    return;
                }
                Log.w("TvHome.Wallpaper", "Cached LAN wallpaper could not be decoded: " + startupCandidate.getName());
            }

            // No usable LAN cache (or its image was damaged): keep a real theme image on screen while
            // the first LAN download and decode run in the background.
            File fallback = startupCandidate != null && !isLanWallpaper(startupCandidate)
                    ? startupCandidate : WallpaperFallbackPolicy.themeFallback(themeFiles);
            while (fallback != null) {
                Bitmap bitmap = decode(fallback, false);
                if (bitmap != null) {
                    showStartupImage(fallback, bitmap, previous);
                    return;
                }
                themeFiles.remove(fallback);
                fallback = WallpaperFallbackPolicy.themeFallback(themeFiles);
            }
            return;
        }

        List<File> playable = playable();
        File first = WallpaperRotation.find(playable, previous);
        if (first == null) first = WallpaperRotation.pick(playable, previous, order, random);
        while (first != null) {
            Bitmap bitmap = decode(first);
            if (bitmap != null) {
                showStartupImage(first, bitmap, previous);
                return;
            }
            files.remove(first);
            playable = playable();
            first = WallpaperRotation.pick(playable, previous, order, random);
        }
    }

    private void showStartupImage(File file, Bitmap bitmap, String previous) {
        show(bitmap);
        displayed = file.getName();
        showCaption(false);
        if (!displayed.equals(previous)) {
            preferences.edit().putString("image", displayed)
                    .putLong("changed", System.currentTimeMillis()).apply();
        }
    }

    private void addImageView() {
        if (imageAdded) return;
        root.addView(image, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        imageAdded = true;
    }

    /** Replace only LAN-managed files; theme wallpapers remain untouched. */
    void setLanFiles(List<File> incoming) {
        String before = collectionKey(files);
        files.removeIf(this::isLanWallpaper);
        if (incoming != null) for (File file : incoming) if (file != null) files.add(file);
        String after = collectionKey(files);
        if (!files.isEmpty()) addImageView();
        if (!before.equals(after)) {
            preloadedNext = null;
            // Do not clear displayed/current here. A replacement is not committed until its bitmap
            // has decoded successfully; this also preserves the last frame for an empty manifest.
            if (lanConfigured) awaitingLanImage = true;
        }
        if (lanConfigured && WallpaperFallbackPolicy.shouldKeepCurrentFrame(current != null, incoming)) {
            awaitingLanImage = true;
            return;
        }
        if (active) update();
    }

    void start() {
        active = true;
        update();
    }

    void stop() {
        active = false;
    }

    /** Drops the wallpaper texture when Home is hidden and Android asks the process to free memory. */
    void releaseForMemoryPressure() {
        if (current == null) return;
        image.setImageDrawable(null);
        // The renderer may still have a queued frame that references this hardware bitmap. Drop our references and
        // let Android reclaim its native buffer after rendering releases it instead of recycling it mid-frame.
        current = null;
        displayed = "";
        root.setBackgroundColor(backgroundColor);
    }

    /** The pictures the rotation picks from now: wallpaper_moods' group for the time of day, or the whole collection. */
    private List<File> lanPlayable() {
        List<File> result = new ArrayList<>();
        for (File file : files) if (isLanWallpaper(file)) result.add(file);
        return result;
    }

    private boolean isLanWallpaper(File file) {
        return file != null && file.getParentFile() != null && file.getParentFile().equals(lanCacheDir);
    }

    private List<File> playable() {
        if (moods.isEmpty()) return files;
        LocalDateTime now = LocalDateTime.now();
        if (!now.toLocalDate().equals(sunDay)) {
            sunDay = now.toLocalDate();
            sun = WallpaperMood.sun(sunDay, latitude, longitude, ZoneId.systemDefault());
        }
        return WallpaperMood.select(files, moods, WallpaperMood.timeOfDay(now.getHour() * 60 + now.getMinute(), sun[0], sun[1]));
    }

    void close() {
        active = false;
        closed = true;
        decoder.shutdownNow();
    }

    void update() {
        if (!active || closed || loading) return;
        List<File> playable;
        if (awaitingLanImage) {
            playable = lanPlayable();
            // An empty/temporarily unavailable manifest is not a request to clear the current frame.
            if (WallpaperFallbackPolicy.shouldWaitForLanImage(playable)) return;
        } else {
            if (files.isEmpty()) return;
            // A picture outside the time of day's group (the group changed) is replaced at once, not after the interval.
            playable = playable();
        }
        if (playable.isEmpty()) return;
        String previous = preferences.getString("image", "");
        File selected = WallpaperRotation.find(playable, previous);
        long changed = preferences.getLong("changed", 0);
        if (selected == null || WallpaperRotation.due(changed, System.currentTimeMillis(), interval)) {
            selected = preloadedNext != null && playable.contains(preloadedNext) && !preloadedNext.getName().equals(previous)
                    ? preloadedNext : WallpaperRotation.pick(playable, previous, order, random);
            preloadedNext = null;
        }
        if (selected == null || (!awaitingLanImage && selected.getName().equals(displayed))) return;
        File next = selected;
        File preload = WallpaperRotation.pick(playable, next.getName(), order, random);
        preloadedNext = preload;
        loading = true;
        decoder.execute(() -> {
            Bitmap bitmap = decode(next);
            if (bitmap != null && preload != null && preload.getParentFile() != null && preload.getParentFile().equals(lanCacheDir))
                LanWallpaperSync.prefetch(appContext, preload);
            root.post(() -> {
                loading = false;
                if (closed || !active) {
                    if (bitmap != null) bitmap.recycle();
                    return;
                }
                if (bitmap == null) {
                    files.remove(next);
                    Log.w("TvHome.Wallpaper", "Skipping unreadable image: " + next.getName());
                    update();
                    return;
                }
                if (awaitingLanImage && !lanPlayable().contains(next)) {
                    bitmap.recycle();
                    return; // The manifest changed while this image was downloading.
                }
                show(bitmap);
                displayed = next.getName();
                awaitingLanImage = false;
                showCaption(true);
                if (!displayed.equals(previous) || changed == 0) {
                    preferences.edit().putString("image", displayed)
                            .putLong("changed", System.currentTimeMillis()).apply();
                }
            });
        });
    }

    /**
     * Small light text under the top-right buttons, above everything else and never focusable. It sits a gap
     * below the buttons' row rather than flush against it; the offset is fixed, so a taller top bar (font scale,
     * an extra date line) eats into that gap — and it has to stay clear of the clock block and of the tiles.
     */
    private static TextView makeCaption(Context context, FrameLayout root) {
        float dp = context.getResources().getDisplayMetrics().density;
        TextView text = new TextView(context);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        text.setTextColor(0xD9FFFFFF);
        text.setShadowLayer(6 * dp, 0, dp, 0xCC000000);
        // Room for the shadow (6 dp of blur, 1 dp down) inside the view: Home's root, and the layer a fade draws
        // through, cut everything at the view's edges, which left a hard-edged dark box around the text. The
        // margins below take the padding back, so the text stays where it was.
        int pad = Math.round(8 * dp);
        text.setPadding(pad, pad, pad, pad);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setMaxWidth(Math.round(520 * dp) + 2 * pad);
        text.setFocusable(false);
        text.setAlpha(0f);
        try {
            text.setTypeface(UiFont.get(context, R.string.font_regular));
        } catch (Exception ignored) {
            // the system font is fine
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        params.topMargin = Math.round(137 * dp) - pad;
        params.setMarginEnd(Math.round(62 * dp) - pad);
        // In a holder of its own, so scrolling can fade it (scrolledAway) without fighting the picture-change fade.
        FrameLayout holder = new FrameLayout(context);
        holder.addView(text, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(holder, params);
        return text;
    }

    /**
     * Home scrolled away from the dock (true) or back to it (false). The caption sits on the screen, not in the
     * grid, so rows scrolled up under it would put the text over the tiles: it fades out while the grid is scrolled.
     */
    void scrolledAway(boolean away) {
        if (caption == null || away == captionAway) return;
        captionAway = away;
        View holder = (View) caption.getParent();
        holder.animate().cancel();
        holder.animate().alpha(away ? 0f : 1f).setDuration(away ? 150 : 300).start();
    }

    /** The displayed picture's name, faded across a change; a picture without a name hides the caption. */
    private void showCaption(boolean fade) {
        if (caption == null) return;
        String name = names.get(displayed);
        caption.animate().cancel();
        if (name == null) {
            caption.setAlpha(0f);
            return;
        }
        caption.setContentDescription(name);
        if (!fade || caption.getAlpha() == 0f) {
            caption.setText(name);
            caption.setAlpha(1f);
            return;
        }
        caption.animate().alpha(0f).setDuration(250).withEndAction(() -> {
            caption.setText(name);
            caption.animate().alpha(1f).setDuration(350).start();
        }).start();
    }

    /** Names plus sizes: enough to notice a different collection without hashing every image. */
    private static String collectionKey(List<File> images) {
        StringBuilder key = new StringBuilder();
        for (File file : images) key.append(file.getName()).append(':').append(file.length())
                .append(':').append(file.lastModified()).append(';');
        return key.toString();
    }

    /** Puts a picture on screen and releases the previous one after a frame has drawn the new one. */
    private void show(Bitmap bitmap) {
        Bitmap old = current;
        current = bitmap;
        // The wallpaper covers the whole root; avoid drawing the fallback colour under it.
        root.setBackground(null);
        image.setImageBitmap(bitmap);
        if (old != null && old != bitmap) image.postDelayed(old::recycle, 500);
    }

    private Bitmap decode(File file) {
        return decode(file, true);
    }

    /** verifyLanCache=false is used only for an already-present startup cache or a theme asset. */
    private Bitmap decode(File file, boolean verifyLanCache) {
        Bitmap decoded = null;
        try {
            if (verifyLanCache && isLanWallpaper(file)
                    && !LanWallpaperSync.ensureCached(appContext, file)) return null;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), bounds);
            int sourceWidth = bounds.outWidth, sourceHeight = bounds.outHeight;
            if (sourceWidth <= 0 || sourceHeight <= 0) return null;
            int sample = WallpaperSize.sampleSize(sourceWidth, sourceHeight, width, height);
            // Retry at progressively smaller power-of-two sizes if a low-memory TV cannot allocate the 4K bitmap.
            for (int attempt = 0; attempt < 5; attempt++) {
                int sampledWidth = Math.max(1, sourceWidth / sample);
                int sampledHeight = Math.max(1, sourceHeight / sample);
                if (!WallpaperSize.accepted(sampledWidth, sampledHeight)) return null;
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = sample;
                options.inPreferredConfig = bitmapConfig;
                options.inPreferredColorSpace = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB);
                options.inMutable = dimColor != 0;
                int[] scale = WallpaperSize.coverScale(sampledWidth, sampledHeight, width, height);
                if (scale != null) {
                    options.inScaled = true;
                    options.inDensity = scale[0];
                    options.inTargetDensity = scale[1];
                }
                try {
                    decoded = BitmapFactory.decodeFile(file.getPath(), options);
                } catch (OutOfMemoryError oom) {
                    decoded = null;
                    sample *= 2;
                    continue;
                }
                if (decoded == null) {
                    sample *= 2;
                    continue;
                }
                if (dimColor != 0) new Canvas(decoded).drawColor(dimColor);
                try {
                    Bitmap gpu = decoded.copy(Bitmap.Config.HARDWARE, false);
                    if (gpu != null) {
                        decoded.recycle();
                        return gpu;
                    }
                } catch (OutOfMemoryError ignored) {
                    // Retain the sampled software bitmap as a safe fallback.
                }
                return decoded;
            }
        } catch (Exception | OutOfMemoryError failure) {
            if (decoded != null && !decoded.isRecycled()) decoded.recycle();
            Log.w("TvHome.Wallpaper", "Wallpaper decode failed: " + file.getName(), failure);
        }
        return null;
    }
}
