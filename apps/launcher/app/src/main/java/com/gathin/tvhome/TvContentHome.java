package com.gathin.tvhome;

import android.content.ActivityNotFoundException;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Featured artwork and Continue Watching, using Android TV's on-device program cards. */
final class TvContentHome implements AutoCloseable {
    static final int REQUEST_LISTINGS = 641;
    private static final long ROTATION_MS = 9_000;
    private static final long REFRESH_MS = 5 * 60_000;
    private final MainActivity activity;
    private final View banner, scrim;
    private final TextView open;
    private final ImageView artwork, transition, frost;
    private final boolean animate;
    private Bitmap wallpaperFrost;
    private final DockDecoration dock;
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final ExecutorService thumbnails = Executors.newFixedThreadPool(2);
    private final ThiraiBackdrops thirai = new ThiraiBackdrops();
    private List<TvHomeCards.Card> preview = Collections.emptyList();
    /** Every card the sources allow, and the mixed rotation drawn from them for when no dock app is followed. */
    private List<TvHomeCards.Card> everything = Collections.emptyList(), mixed = Collections.emptyList();
    /** The dock app in focus, the app whose cards are showing (null for the mix), and one whose artwork failed. */
    private String wantedApp, shownApp, failedApp;
    private final Runnable follow = this::followWanted;
    private final TextView facts, synopsis;
    private final LinearLayout dots, details;
    private TvHomeCards.Card selected;
    private TvContinueWatching watchDialog;
    private boolean expanded, loading, defaultFocus = false;   // Home always opens on the dock
    /** The banner has focus and the dock has faded away: the text sits lower and the dots near the bottom. */
    private boolean fullScreen;
    /** The expanded grid's opaque frost covers the banner: its artwork and scrim need not be painted. */
    private boolean underFrost;
    private View watchFocusAfterPermission;
    private boolean resumed;
    private int index, pendingDirection;
    private long lastRead;
    private int emptyReads;

    // Home may now beat the network and TV provider. Bound retries on TVs without any cards.
    static long refreshDelay(int misses) {
        if (misses == 1) return 10_000;
        if (misses == 2) return 30_000;
        if (misses == 3) return 60_000;
        return REFRESH_MS;
    }
    private final Runnable rotate = () -> movePreview(1);
    private final Runnable refresh = this::refreshWhenDue;

    TvContentHome(MainActivity activity, DockDecoration dock, Bitmap wallpaperFrost, boolean animate) {
        this.activity = activity;
        this.dock = dock;
        this.animate = animate;
        banner = activity.findViewById(R.id.tv_content_banner);
        open = activity.findViewById(R.id.tv_content_open);
        details = activity.findViewById(R.id.tv_content_details);
        facts = activity.findViewById(R.id.tv_content_facts);
        synopsis = activity.findViewById(R.id.tv_content_synopsis);
        dots = activity.findViewById(R.id.tv_content_dots);
        // The carousel dots sit centred just above the dock rather than in the text column.
        ((android.view.ViewGroup) dots.getParent()).removeView(dots);
        ((android.view.ViewGroup) activity.findViewById(R.id.root)).addView(dots,
                new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL));
        scrim = activity.findViewById(R.id.tv_content_scrim);
        artwork = activity.findViewById(R.id.tv_content_art);
        transition = activity.findViewById(R.id.tv_content_transition);
        frost = activity.findViewById(R.id.scene_frost);
        setWallpaperFrost(wallpaperFrost);
        open.setOnClickListener(v -> {
            if (selected != null) launch(selected);
        });
        // The button shows only while the banner has focus; resting over the dock the banner is just the title.
        // Faded rather than hidden, so it stays focusable.
        open.setAlpha(0f);
        open.setOnFocusChangeListener((v, hasFocus) -> showFocused(hasFocus));
        open.setOnKeyListener((v, code, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (event.getRepeatCount() == 0) movePreview(-1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (event.getRepeatCount() == 0) movePreview(1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                    activity.focusTopControlsFromBanner();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    activity.focusDockFromBanner();
                    return true;
                default:
                    return false;
            }
        });
    }

    void resume() {
        resumed = true;
        if (!TvPreviewSettings.featured(activity)) {
            clearPreview();
            return;
        }
        if (TvHomeCards.allowed(activity)) {
            refreshWhenDue();
        } else if (!activity.getPreferences(0).getBoolean("tv_listings_prompted", false)) {
            requestPermission();
        } else if (selected != null) {
            clearPreview();
        }
        scheduleRotation();
    }

    private void clearPreview() {
        artwork.removeCallbacks(rotate);
        if (selected == null) return;
        selected = null;
        preview = Collections.emptyList();
        everything = mixed = Collections.emptyList();
        shownApp = failedApp = null;
        transition.animate().cancel();
        transition.setVisibility(View.GONE);
        transition.setImageDrawable(null);
        artwork.setImageDrawable(null);
        artwork.setVisibility(View.GONE);
        scrim.setVisibility(View.GONE);
        activity.setArtCovers(false);
        showFrost(wallpaperFrost);
        updateVisibility();
        lastRead = 0;
    }

    void pause() {
        resumed = false;
        artwork.removeCallbacks(rotate);
        artwork.removeCallbacks(follow);
        artwork.removeCallbacks(refresh);
    }

    private void refreshWhenDue() {
        artwork.removeCallbacks(refresh);
        if (BuildConfig.ONEPLUS_TV && selected != null) return;
        if (!resumed || !TvHomeCards.allowed(activity) || !TvPreviewSettings.featured(activity)) return;
        long untilDue = refreshDelay(emptyReads) - (android.os.SystemClock.elapsedRealtime() - lastRead);
        if (lastRead == 0 || untilDue <= 0) {
            if (!loading) loadPreview(true, null, null, 0, 1);
            untilDue = loading ? 1_000 : REFRESH_MS;
        }
        artwork.postDelayed(refresh, untilDue);
    }

    void windowFocusChanged(boolean focused) {
        if (focused) scheduleRotation();
        else artwork.removeCallbacks(rotate);
    }

    private void scheduleRotation() {
        artwork.removeCallbacks(rotate);
        if (BuildConfig.ONEPLUS_TV) return;
        boolean counting = resumed && activity.hasWindowFocus() && !expanded && watchDialog == null
                && !loading && selected != null && preview.size() > 1;
        if (counting) artwork.postDelayed(rotate, ROTATION_MS);
    }

    private void movePreview(int direction) {
        artwork.removeCallbacks(rotate);
        if (loading) {
            pendingDirection = direction;
            return;
        }
        // Only sample the provider again on a deliberate Left/Right after the catalogue ages.
        if (BuildConfig.ONEPLUS_TV && android.os.SystemClock.elapsedRealtime() - lastRead >= REFRESH_MS) {
            loadPreview(true, null, null, 0, direction);
        } else if (preview.size() > 1) {
            loadPreview(false, preview, shownApp, index + direction, direction);
        }
    }

    /**
     * The dock moved to this app: after a short pause (so sweeping along the dock does not fetch every app's
     * artwork) the banner shows that app's own cards, or goes back to the mix when it publishes none.
     */
    private long followAfter;
    private long quietAfter;
    private Runnable deferredPreview;

    // A provider result can arrive in the middle of a D-pad sweep. Keep the displayed
    // banner intact until focus settles. Only one loader result can be outstanding.
    private void commitWhenIdle(Runnable result) {
        if (activity.isDestroyed()) return;
        long wait = quietAfter - android.os.SystemClock.uptimeMillis();
        if (BuildConfig.ONEPLUS_TV && resumed && !hasBannerFocus() && wait > 0) {
            deferredPreview = () -> commitWhenIdle(result);
            artwork.postDelayed(deferredPreview, wait);
            return;
        }
        deferredPreview = null;
        result.run();
    }


    void followApp(String pkg) {
        if (BuildConfig.ONEPLUS_TV) quietAfter = android.os.SystemClock.uptimeMillis() + 300;
        wantedApp = pkg;
        artwork.removeCallbacks(follow);
        int delay = BuildConfig.ONEPLUS_TV ? 750 : 280;
        followAfter = android.os.SystemClock.uptimeMillis() + delay;
        artwork.postDelayed(follow, delay);
        if (BuildConfig.ONEPLUS_TV) scheduleRotation();
    }

    private void followWanted() {
        if (!resumed || loading || selected == null || everything.isEmpty()) return;
        long remaining = followAfter - android.os.SystemClock.uptimeMillis();
        if (BuildConfig.ONEPLUS_TV && remaining > 0) {
            artwork.removeCallbacks(follow);
            artwork.postDelayed(follow, remaining);
            return;
        }
        List<TvHomeCards.Card> own = cardsFor(everything, wantedApp);
        String app = own.isEmpty() ? null : wantedApp;
        if (Objects.equals(app, shownApp) || (app != null && app.equals(failedApp))) return;
        loadPreview(false, own.isEmpty() ? mixed : own, app, 0, 1);
    }

    private static List<TvHomeCards.Card> cardsFor(List<TvHomeCards.Card> cards, String pkg) {
        return TvPreviewOrder.forApp(cards, pkg, card -> card.open.getPackage(), card -> card.title,
                card -> card.previewPriority);
    }

    private void requestPermission() {
        activity.getPreferences(0).edit().putBoolean("tv_listings_prompted", true).apply();
        activity.requestPermissions(new String[]{TvHomeCards.PERMISSION}, REQUEST_LISTINGS);
    }

    void permissionResult() {
        View returnFocus = watchFocusAfterPermission;
        watchFocusAfterPermission = null;
        if (TvHomeCards.allowed(activity)) {
            if (TvPreviewSettings.featured(activity)) loadPreview(true, null, null, 0, 1);
            if (returnFocus != null) showWatchNext(returnFocus);
        } else if (returnFocus != null) {
            Toast.makeText(activity, R.string.tv_card_grant, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * The banner's focused look: the button shows, the dock and the rows fade away and the top bar dims, or all
     * of that undone. Also run when focus is already on the button (after Home), where no focus change fires.
     */
    private void showFocused(boolean hasFocus) {
        // Keep the OnePlus header opaque to avoid redrawing it with translucent effects on Up.
        if (!BuildConfig.ONEPLUS_TV) activity.setTopFaded(hasFocus);
        // Up to the recent-apps island keeps the full-screen layout still; anywhere else brings the dock back.
        if (hasFocus) activity.setDockHidden(true);
        else open.post(() -> {
            if (!open.isFocused() && !activity.islandOpen()) activity.setDockHidden(false);
        });
        if (animate) open.animate().cancel();
        if (animate) open.animate().alpha(hasFocus ? 1f : 0f).setDuration(hasFocus ? 200 : 120).start();
        else open.setAlpha(hasFocus ? 1f : 0f);
    }

    boolean focusBanner() {
        if (!open.isShown()) return false;
        if (open.isFocused()) showFocused(true);   // no focus change will fire to set the look
        else if (!open.requestFocus()) return false;
        activity.parkDockForBanner();
        return true;
    }

    boolean hasBannerFocus() {
        return open.isFocused();
    }

    boolean takeDefaultFocus() {
        if (!defaultFocus || !focusBanner()) return false;
        defaultFocus = false;
        return true;
    }

    /** Home pressed: back on the dock, not the full-screen banner. */
    void homePressed() {
        defaultFocus = false;
    }

    void keepFocusWhileLoading() {
        if (selected == null) defaultFocus = false;
        if (BuildConfig.ONEPLUS_TV) quietAfter = android.os.SystemClock.uptimeMillis() + 300;
    }

    /**
     * Banner focused, dock gone: like a full-screen top shelf the text block settles lower and the dots move to
     * the bottom centre; back over the dock when the dock returns.
     */
    void setFullScreen(boolean full) {
        if (fullScreen == full) return;
        fullScreen = full;
        float density = activity.getResources().getDisplayMetrics().density;
        float drop = full ? 72 * density : 0f;
        // Only the movement is animated here, so the island's dimming fade on the same views runs on undisturbed.
        if (animate) {
            android.view.animation.Interpolator ease = new android.view.animation.DecelerateInterpolator(1.6f);
            banner.animate().translationY(drop).setDuration(240).setInterpolator(ease).start();
            dots.animate().translationY(dotsTop()).setDuration(240).setInterpolator(ease).start();
        } else {
            banner.setTranslationY(drop);
            dots.setTranslationY(dotsTop());
        }
    }

    void setUnderFrost(boolean covered) {
        if (underFrost == covered) return;
        underFrost = covered;
        if (selected == null) return;
        artwork.setVisibility(covered ? View.INVISIBLE : View.VISIBLE);
        if (covered) transition.setVisibility(View.GONE);
    }

    /** Fades the banner and its dots out behind the frost while the recent-apps island is open. */
    void dim(boolean dimmed) {
        float to = dimmed ? 0f : 1f;
        banner.animate().alpha(to).setDuration(animate ? 220 : 0).start();
        dots.animate().alpha(to).setDuration(animate ? 220 : 0).start();
    }

    /** Re-places the dots once the dock has settled after the rows fold back. */
    void placeDots() {
        if (!fullScreen) dots.setTranslationY(dotsTop());
        placeBanner();
    }

    /**
     * The title block's foot follows the dock: tiles grow and shrink with Apps per row, so a fixed margin let
     * a taller dock run over the synopsis. It sits a little above the dots.
     */
    private void placeBanner() {
        int rootHeight = ((View) banner.getParent()).getHeight();
        if (rootHeight <= 0) return;
        float density = activity.getResources().getDisplayMetrics().density;
        android.widget.FrameLayout.LayoutParams place = (android.widget.FrameLayout.LayoutParams) banner.getLayoutParams();
        int wanted = Math.max(Math.round(120 * density), rootHeight - activity.dockTop() + Math.round(44 * density));
        if (place.bottomMargin != wanted) {
            place.bottomMargin = wanted;
            banner.setLayoutParams(place);
        }
    }

    /** Just above the dock, or near the bottom edge while the banner fills the screen. */
    private float dotsTop() {
        float density = activity.getResources().getDisplayMetrics().density;
        if (!fullScreen) return activity.dockTop() - 26 * density;
        return ((View) dots.getParent()).getHeight() - 52 * density;
    }

    void setExpanded(boolean expanded) {
        this.expanded = expanded;
        updateVisibility();
        scheduleRotation();
    }

    private void updateVisibility() {
        // The banner fades out as the rows slide up over it, and back in when they return.
        boolean shown = !expanded && selected != null;
        boolean visible = banner.getVisibility() == View.VISIBLE;
        if (animate && shown != visible) {
            banner.animate().cancel();
            if (shown) {
                banner.setAlpha(0f);
                banner.setVisibility(View.VISIBLE);
                banner.animate().alpha(1f).setDuration(220).start();
            } else {
                banner.animate().alpha(0f).setDuration(150).withEndAction(() -> {
                    if (expanded || selected == null) banner.setVisibility(View.GONE);
                    banner.setAlpha(1f);
                }).start();
            }
        } else {
            banner.setVisibility(shown ? View.VISIBLE : View.GONE);
        }
        if (banner.getVisibility() == View.VISIBLE) showDots();
        else dots.setVisibility(View.GONE);
    }

    /**
     * Shows a card from {@code source} (the cards of {@code app}, or the mix when null), starting at {@code start}
     * and stepping by {@code direction} past cards whose artwork fails. A refresh reads the provider again and
     * picks the followed app's cards or the mix itself.
     */
    private static String identity(TvHomeCards.Card card) {
        return card.open.getPackage() + "/" + card.key;
    }

    private void loadPreview(boolean refresh, List<TvHomeCards.Card> source, String app, int start, int direction) {
        if (loading || loader.isShutdown() || !TvPreviewSettings.featured(activity)) return;
        loading = true;
        String keep = selected == null ? null : selected.key;
        String want = wantedApp;
        boolean manualRefresh = BuildConfig.ONEPLUS_TV && refresh;
        String chosen = manualRefresh ? TvPreviewSettings.chosenCard(activity) : null;
        int previousIndex = index;
        loader.execute(() -> {
            List<TvHomeCards.Card> all = everything, mix = mixed, cards = source;
            String showing = app;
            if (refresh) {
                java.util.Set<String> sources = TvPreviewSettings.sources(activity);
                all = TvHomeCards.read(activity, false);
                all.removeIf(card -> !TvPreviewSettings.includes(sources, card.open.getPackage()));
                mix = TvPreviewOrder.select(all, card -> card.open.getPackage(), card -> card.title,
                        card -> card.previewPriority);
                List<TvHomeCards.Card> own = cardsFor(all, want);
                showing = own.isEmpty() ? null : want;
                cards = own.isEmpty() ? mix : own;
            }
            Bitmap bitmap = null;
            int result = -1;
            int first = manualRefresh
                    ? ManualPreview.start(cards, TvContentHome::identity, chosen, keep == null ? 0 : direction)
                    : start;
            if (refresh && !manualRefresh && keep != null) {
                if (previousIndex < cards.size() && keep.equals(cards.get(previousIndex).key)) {
                    result = previousIndex;
                } else {
                    for (int i = 0; i < cards.size(); i++) if (keep.equals(cards.get(i).key)) {
                        result = i;
                        break;
                    }
                }
            }
            if (result < 0) {
                for (int i = 0; i < Math.min(cards.size(), 8); i++) {
                    if (!TvPreviewSettings.featured(activity)) break;
                    int candidate = Math.floorMod(first + direction * i, cards.size());
                    TvHomeCards.Card card = cards.get(candidate);
                    bitmap = previewArtwork(card);
                    if (bitmap != null) {
                        result = candidate;
                        break;
                    }
                }
            }
            int selectedIndex = result;
            Bitmap art = bitmap == null ? null : withScrim(bitmap);
            List<TvHomeCards.Card> available = cards, every = all, mixture = mix;
            String shown = showing;
            Bitmap blurred = art == null ? null : SoftBlur.of(art);
            String service = art == null ? "" : TvHomeCards.appName(activity, available.get(selectedIndex).open.getPackage());
            if (art != null) art.prepareToDraw();
            activity.runOnUiThread(() -> commitWhenIdle(() -> {
                loading = false;
                if (activity.isDestroyed() || !TvHomeCards.allowed(activity) || !TvPreviewSettings.featured(activity)) return;
                if (refresh) {
                    emptyReads = BuildConfig.ONEPLUS_TV && selectedIndex < 0 && selected == null
                            ? Math.min(4, emptyReads + 1) : 0;
                    lastRead = android.os.SystemClock.elapsedRealtime();
                    if (manualRefresh && selected != null && selectedIndex < 0) return;
                    if (!manualRefresh || selectedIndex < 0) refreshWhenDue();
                    else artwork.removeCallbacks(TvContentHome.this.refresh);
                    if (available.isEmpty()) {
                        clearPreview();
                        return;
                    }
                    everything = every;
                    mixed = mixture;
                    failedApp = null;
                }
                if (BuildConfig.ONEPLUS_TV && selected != null && !hasBannerFocus()
                        && !Objects.equals(want, wantedApp)) {
                    // Stale artwork must not start a full-screen redraw for the previous tile.
                    pendingDirection = 0;
                    artwork.removeCallbacks(follow);
                    if (resumed) artwork.post(follow);
                    scheduleRotation();
                    return;
                }
                if (selectedIndex >= 0) {
                    preview = available;
                    shownApp = shown;
                    index = selectedIndex;
                    if (art != null) render(available.get(index), art, blurred, service);
                    takeDefaultFocus();
                } else if (shown != null) {
                    failedApp = shown;
                }
                // The dock may have moved on while this loaded.
                if (!BuildConfig.ONEPLUS_TV) artwork.post(follow);
                int pending = pendingDirection;
                pendingDirection = 0;
                if (pending != 0 && resumed && !expanded && activity.hasWindowFocus()) movePreview(pending);
                else scheduleRotation();
            }));
        });
    }

    private Bitmap previewArtwork(TvHomeCards.Card card) {
        boolean netflix = TvHomeCards.NETFLIX.equals(card.open.getPackage());
        if (netflix) {
            Bitmap backdrop = thirai.artwork(activity, card);
            if (backdrop != null) return cropLandscape(backdrop);
        }
        Bitmap source = TvHomeCards.artwork(activity, card, true);
        if (source == null) return null;
        return netflix ? frameNetflixArtwork(source) : cropLandscape(source);
    }

    private void render(TvHomeCards.Card card, Bitmap image, Bitmap blurred, String service) {
        selected = card;
        if (BuildConfig.ONEPLUS_TV) TvPreviewSettings.rememberCard(activity, identity(card));
        transition.animate().cancel();
        if (transition.getVisibility() == View.VISIBLE) artwork.setImageDrawable(transition.getDrawable());
        if (animate && artwork.isShown() && !expanded && activity.hasWindowFocus()) {
            transition.setImageBitmap(image);
            transition.setAlpha(0f);
            transition.setVisibility(View.VISIBLE);
            transition.animate().alpha(1f).setDuration(320).withEndAction(() -> {
                artwork.setImageBitmap(image);
                transition.setVisibility(View.GONE);
                transition.setImageDrawable(null);
            }).start();
        } else {
            artwork.setImageBitmap(image);
            transition.setVisibility(View.GONE);
            transition.setImageDrawable(null);
        }
        artwork.setVisibility(underFrost ? View.INVISIBLE : View.VISIBLE);
        activity.setArtCovers(true);
        showFrost(blurred);
        ((TextView) activity.findViewById(R.id.tv_content_title)).setText(card.title);
        show(facts, card.facts);
        show(synopsis, card.description);
        showDots();
        if (animate && details.isShown() && activity.hasWindowFocus()) {
            details.setAlpha(0f);
            details.setTranslationX(-12 * activity.getResources().getDisplayMetrics().density);
            details.animate().alpha(1f).translationX(0f).setDuration(260)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        }
        open.setText(service.isEmpty() ? activity.getString(R.string.tv_content_open)
                : activity.getString(R.string.tv_content_open_in, service));
        open.setContentDescription(activity.getString(R.string.tv_content_open_label, card.title));
        updateVisibility();
    }

    void setWallpaperFrost(Bitmap bitmap) {
        wallpaperFrost = bitmap;
        if (selected == null) showFrost(bitmap);
    }

    private void showFrost(Bitmap bitmap) {
        QuickSettingsActivity.frost = bitmap;
        BitmapDrawable blur = bitmap == null ? null : new BitmapDrawable(activity.getResources(), bitmap);
        if (blur != null) blur.setFilterBitmap(true);
        frost.setImageDrawable(blur);
        if (dock != null) dock.setSceneFrost(bitmap == null ? null : new SceneFrost(bitmap, activity.findViewById(R.id.root)));
        activity.findViewById(R.id.grid).invalidate();
    }

    private static void show(TextView view, String value) {
        view.setText(value);
        view.setVisibility(value == null ? View.GONE : View.VISIBLE);
    }

    /**
     * One slim bar per card, centred just above the dock, the current one longer and bright. Static on purpose: nothing
     * redraws between cards, so an idle Home costs no frames. Hidden for a single card.
     */
    private void showDots() {
        int count = Math.min(preview.size(), 10);
        dots.setVisibility(count > 1 && !expanded ? View.VISIBLE : View.GONE);
        placeBanner();
        if (count < 2) return;
        float density = activity.getResources().getDisplayMetrics().density;
        if (!fullScreen) dots.setTranslationY(dotsTop());
        while (dots.getChildCount() > count) dots.removeViewAt(dots.getChildCount() - 1);
        while (dots.getChildCount() < count) {
            GradientDrawable bar = new GradientDrawable();
            bar.setCornerRadius(2 * density);
            View dot = new View(activity);
            dot.setBackground(bar);
            dots.addView(dot);
        }
        for (int i = 0; i < count; i++) {
            View dot = dots.getChildAt(i);
            boolean current = i == index;
            int width = Math.round((current ? 26 : 10) * density);
            if (dot.getLayoutParams().width != width) {
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(width, Math.round(3 * density));
                size.setMarginEnd(Math.round(5 * density));
                dot.setLayoutParams(size);
            }
            ((GradientDrawable) dot.getBackground()).setColor(current ? 0xF2FFFFFF : 0x59FFFFFF);
        }
    }

    /**
     * The artwork at no more than 1280 wide with the text-side darkening (tv_content_scrim) painted into it once,
     * here on the loader thread: the screen then draws one full-screen image per frame instead of an image plus
     * a gradient over it, and the smaller texture uploads faster and holds about half the memory of a 1080p one.
     */
    private Bitmap withScrim(Bitmap source) {
        int width = Math.min(source.getWidth(), 1280);
        int height = Math.max(1, Math.round(width * source.getHeight() / (float) source.getWidth()));
        Bitmap baked = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(baked);
        canvas.drawBitmap(source, null, new android.graphics.Rect(0, 0, width, height),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        android.graphics.drawable.Drawable shade = activity.getDrawable(R.drawable.tv_content_scrim).mutate();
        shade.setBounds(0, 0, width, height);
        shade.draw(canvas);
        return baked;
    }

    private static Bitmap cropLandscape(Bitmap source) {
        int width = source.getWidth(), height = source.getHeight();
        int croppedHeight = Math.min(height, width * 9 / 16);
        int croppedWidth = Math.min(width, height * 16 / 9);
        return Bitmap.createBitmap(source, (width - croppedWidth) / 2, (height - croppedHeight) / 2,
                Math.max(1, croppedWidth), Math.max(1, croppedHeight));
    }

    private static Bitmap frameNetflixArtwork(Bitmap source) {
        Bitmap scene = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(scene);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Bitmap backdrop = Bitmap.createScaledBitmap(cropLandscape(source), 24, 14, true);
        canvas.drawBitmap(backdrop, null, new RectF(0, 0, scene.getWidth(), scene.getHeight()), paint);
        canvas.drawColor(0xA0111420);

        // Leave room for the title on the left, profile controls above, and the dock below.
        RectF bounds = new RectF(610, 104, 1220, 427);
        float scale = Math.min(bounds.width() / source.getWidth(), bounds.height() / source.getHeight());
        float halfWidth = source.getWidth() * scale / 2f;
        float halfHeight = source.getHeight() * scale / 2f;
        RectF image = new RectF(bounds.centerX() - halfWidth, bounds.centerY() - halfHeight,
                bounds.centerX() + halfWidth, bounds.centerY() + halfHeight);
        Path corners = new Path();
        corners.addRoundRect(image, 15, 15, Path.Direction.CW);
        canvas.clipPath(corners);
        canvas.drawBitmap(source, null, image, paint);
        return scene;
    }

    void showWatchNext() {
        showWatchNext(open);
    }

    void showWatchNext(View returnFocus) {
        if (watchDialog != null) return;
        if (!TvHomeCards.allowed(activity)) {
            watchFocusAfterPermission = returnFocus;
            requestPermission();
            return;
        }
        TvContinueWatching dialog = new TvContinueWatching(activity);
        watchDialog = dialog;
        dialog.setOnDismissListener(v -> {
            watchDialog = null;
            if (returnFocus == open || !returnFocus.requestFocus()) focusBanner();
        });
        dialog.present();
        loadWatchCards(dialog);
    }

    private void loadWatchCards(TvContinueWatching dialog) {
        thumbnails.execute(() -> {
            List<TvHomeCards.Card> cards = TvHomeCards.read(activity, true);
            activity.runOnUiThread(() -> {
                if (!dialog.isShowing() || activity.isDestroyed()) return;
                long cleared = TvPreviewSettings.watchClearedAt(activity);
                Set<String> hidden = TvPreviewSettings.hiddenWatchCards(activity);
                Set<String> migrated = new HashSet<>();
                cards.removeIf(card -> {
                    boolean known = hidden.contains(card.watchIdentity);
                    boolean hide = TvWatchHistory.hidden(known, cleared, card.recency);
                    if (hide && !known) migrated.add(card.watchIdentity);
                    return hide;
                });
                TvPreviewSettings.hideWatchCards(activity, migrated);
                Set<String> visible = new HashSet<>();
                for (TvHomeCards.Card card : cards) visible.add(card.watchIdentity);
                dialog.showCards(cards, thumbnails, card -> {
                    dialog.dismiss();
                    launch(card);
                }, cleared > 0 || !hidden.isEmpty(), () -> {
                    TvPreviewSettings.hideWatchCards(activity, visible);
                    loadWatchCards(dialog);
                }, () -> {
                    TvPreviewSettings.restoreWatchList(activity);
                    loadWatchCards(dialog);
                });
            });
        });
    }

    private void launch(TvHomeCards.Card card) {
        try {
            activity.startActivity(card.open);
            if (BuildConfig.ONEPLUS_TV && QuickSwitch.eligible(card.open.getPackage()))
                LastOpened.record(activity, card.open.getPackage());
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(activity, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    @Override public void close() {
        pause();
        if (deferredPreview != null) artwork.removeCallbacks(deferredPreview);
        details.animate().cancel();
        transition.animate().cancel();
        if (watchDialog != null) watchDialog.dismiss();
        loader.shutdownNow();
        thumbnails.shutdownNow();
    }
}
