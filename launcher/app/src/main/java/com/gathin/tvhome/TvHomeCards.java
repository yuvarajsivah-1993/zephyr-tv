package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.tv.TvContract;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Only searchable program cards exposed by Android's TV provider under TV Listings access. */
final class TvHomeCards {
    static final String PERMISSION = "android.permission.READ_TV_LISTINGS";
    static final String NETFLIX = "com.netflix.ninja";

    static final class Card {
        final String key, title, detail, watchIdentity;
        /** The publisher's synopsis, and a "Drama · 2024 · S1 E3 · 2h 14m · U/A 13+ · ★ 4.5" line; either may be null. */
        final String description, facts;
        final Uri poster, thumbnail;
        final Intent open;
        final long recency, previewPriority;
        final int position, duration;

        Card(String key, String title, String detail, Uri poster, Uri thumbnail, Intent open,
             long recency, long previewPriority, int position, int duration, String watchIdentity,
             String description, String facts) {
            this.key = key;
            this.title = title;
            this.detail = detail;
            this.poster = poster;
            this.thumbnail = thumbnail;
            this.open = open;
            this.recency = recency;
            this.previewPriority = previewPriority;
            this.position = position;
            this.duration = duration;
            this.watchIdentity = watchIdentity;
            this.description = description;
            this.facts = facts;
        }
    }

    static boolean allowed(Context context) {
        return context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    static String appName(Context context, String packageName) {
        if (packageName == null) return "";
        PackageManager pm = context.getPackageManager();
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString();
        } catch (PackageManager.NameNotFoundException ignored) {
            return "";
        }
    }

    static List<Card> read(Context context, boolean watchNext) {
        List<Card> cards = new ArrayList<>();
        Uri uri = watchNext ? TvContract.WatchNextPrograms.CONTENT_URI : TvContract.PreviewPrograms.CONTENT_URI;
        String[] projection = watchNext ? new String[]{"_id", "package_name", "title", "episode_title",
                "poster_art_uri", "thumbnail_uri", "intent_uri", "watch_next_type",
                "last_engagement_time_utc_millis", "last_playback_position_millis", "duration_millis", "browsable",
                "internal_provider_id", "season_display_number", "episode_display_number"} : null;
        long now = System.currentTimeMillis();
        LocalDate today = LocalDate.now();
        try (Cursor rows = context.getContentResolver().query(uri, projection, null, null, null)) {
            if (rows == null) return cards;
            int id = rows.getColumnIndexOrThrow("_id");
            int packageName = rows.getColumnIndexOrThrow("package_name");
            int titleColumn = rows.getColumnIndexOrThrow("title");
            int detail = rows.getColumnIndexOrThrow("episode_title");
            int posterArt = rows.getColumnIndexOrThrow("poster_art_uri");
            int thumbnail = rows.getColumnIndexOrThrow("thumbnail_uri");
            int intent = rows.getColumnIndexOrThrow("intent_uri");
            int rank = rows.getColumnIndexOrThrow(watchNext ? "last_engagement_time_utc_millis" : "weight");
            int browsable = rows.getColumnIndexOrThrow("browsable");
            int live = rows.getColumnIndex("live");
            int start = rows.getColumnIndex("start_time_utc_millis");
            int end = rows.getColumnIndex("end_time_utc_millis");
            int release = rows.getColumnIndex("release_date");
            int genre = rows.getColumnIndex("canonical_genre");
            int freeGenre = rows.getColumnIndex("genre");
            int shortDescription = rows.getColumnIndex("short_description");
            int longDescription = rows.getColumnIndex("long_description");
            int length = rows.getColumnIndex("duration_millis");
            int rating = rows.getColumnIndex("content_rating");
            int reviewStyle = rows.getColumnIndex("review_rating_style");
            int review = rows.getColumnIndex("review_rating");
            int season = rows.getColumnIndex("season_display_number");
            int episode = rows.getColumnIndex("episode_display_number");
            while (rows.moveToNext()) {
                if (rows.getInt(browsable) == 0) continue;
                String publisher = rows.getString(packageName);
                // Moonlight publishes PC and game shortcuts as Preview cards alongside streaming titles.
                if ("com.limelight".equals(publisher)) continue;
                if (watchNext && rows.getInt(7) != TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                        && rows.getInt(7) != TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT) continue;
                String title = rows.getString(titleColumn);
                if (title == null || title.trim().isEmpty()) continue;
                Uri poster = imageUri(rows.getString(posterArt));
                Uri thumb = imageUri(rows.getString(thumbnail));
                if (!watchNext && poster == null && thumb == null) continue;
                Intent target = openIntent(context.getPackageManager(), publisher, rows.getString(intent));
                if (target == null) continue;
                long priority = watchNext ? 0 : TvPreviewOrder.priority(
                        genre < 0 ? null : rows.getString(genre), number(rows, live) == 1,
                        number(rows, start), number(rows, end), release < 0 ? null : rows.getString(release), now, today);
                String episodeTitle = rows.getString(detail);
                String watchIdentity = watchNext ? TvWatchHistory.identity(publisher, title, episodeTitle,
                        rows.getString(12), rows.getString(13), rows.getString(14)) : null;
                cards.add(new Card((watchNext ? "watch:" : "preview:") + rows.getLong(id),
                        title, episodeTitle, poster, thumb, target, rows.getLong(rank), priority,
                        watchNext ? rows.getInt(9) : 0, watchNext ? rows.getInt(10) : 0, watchIdentity,
                        description(text(rows, shortDescription), text(rows, longDescription)),
                        facts(text(rows, freeGenre), text(rows, genre), text(rows, release), text(rows, season),
                                text(rows, episode), number(rows, length), text(rows, rating),
                                reviewStyle < 0 || rows.isNull(reviewStyle) ? -1 : rows.getInt(reviewStyle),
                                text(rows, review))));
            }
        } catch (IllegalArgumentException | SecurityException ignored) {
            // Some Android TV firmware does not expose these tables to third-party launchers.
        }
        cards.sort(Comparator.comparingLong((Card card) -> card.recency).reversed());
        return cards;
    }

    private static long number(Cursor rows, int column) {
        return column < 0 ? 0 : rows.getLong(column);
    }

    private static String text(Cursor rows, int column) {
        if (column < 0 || rows.isNull(column)) return null;
        String value = rows.getString(column).trim();
        return value.isEmpty() ? null : value;
    }

    private static String description(String brief, String full) {
        return brief != null ? brief : full;
    }

    /** Only what the publisher filled in, in the order a viewer scans it: what, when, which episode, how long, for whom. */
    static String facts(String freeGenre, String canonicalGenre, String release, String season, String episode,
                        long durationMillis, String contentRating, int reviewStyle, String review) {
        List<String> parts = new ArrayList<>();
        String genre = genre(freeGenre, canonicalGenre);
        if (genre != null) parts.add(genre);
        if (release != null && release.matches("\\d{4}.*")) parts.add(release.substring(0, 4));
        if (episode != null) parts.add(season != null ? "S" + season + " E" + episode : "E" + episode);
        String length = length(durationMillis);
        if (length != null) parts.add(length);
        String rating = rating(contentRating);
        if (rating != null) parts.add(rating);
        if (review != null && reviewStyle == TvContract.PreviewPrograms.REVIEW_RATING_STYLE_STARS) {
            parts.add("\u2605 " + review);
        } else if (review != null && reviewStyle == TvContract.PreviewPrograms.REVIEW_RATING_STYLE_PERCENTAGE) {
            parts.add(review + "%");
        }
        return parts.isEmpty() ? null : String.join("  \u00B7  ", parts);
    }

    private static String genre(String free, String canonical) {
        if (free != null) return free.split(",")[0].trim();
        if (canonical == null) return null;
        String[] decoded = TvContract.Programs.Genres.decode(canonical);
        if (decoded.length == 0 || decoded[0].isEmpty()) return null;
        // ANIMAL_WILDLIFE reads as "Animal wildlife".
        String words = decoded[0].replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    private static String length(long millis) {
        long minutes = Math.round(millis / 60_000.0);
        if (minutes < 1) return null;
        android.icu.text.MeasureFormat format = android.icu.text.MeasureFormat.getInstance(Locale.getDefault(),
                android.icu.text.MeasureFormat.FormatWidth.NARROW);
        android.icu.util.Measure mins = new android.icu.util.Measure(minutes % 60, android.icu.util.MeasureUnit.MINUTE);
        if (minutes < 60) return format.formatMeasures(mins);
        android.icu.util.Measure hours = new android.icu.util.Measure(minutes / 60, android.icu.util.MeasureUnit.HOUR);
        return minutes % 60 == 0 ? format.formatMeasures(hours) : format.formatMeasures(hours, mins);
    }

    /** "com.android.tv/IN_TV/IN_TV_UA13" reads as "UA13"; only the first of several ratings. */
    private static String rating(String encoded) {
        if (encoded == null) return null;
        String first = encoded.split(",")[0];
        String name = first.substring(first.lastIndexOf('/') + 1);
        java.util.regex.Matcher system = java.util.regex.Pattern.compile("^[A-Z]{2}_[A-Z]+_(.+)$").matcher(name);
        name = system.matches() ? system.group(1) : name;
        return name.isEmpty() ? null : name.replace('_', ' ');
    }

    private static Intent openIntent(PackageManager packages, String publisher, String encoded) {
        if (publisher == null || encoded == null || encoded.isEmpty()) return null;
        try {
            Intent target = Intent.parseUri(encoded, Intent.URI_INTENT_SCHEME);
            if (!Intent.ACTION_VIEW.equals(target.getAction()) || target.getSelector() != null) return null;
            ComponentName component = target.getComponent();
            if (component != null && !publisher.equals(component.getPackageName())) return null;
            if (target.getPackage() != null && !publisher.equals(target.getPackage())) return null;
            target.setPackage(publisher);
            target.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ResolveInfo resolved = packages.resolveActivity(target, PackageManager.MATCH_DEFAULT_ONLY);
            if (resolved == null || resolved.activityInfo == null || !resolved.activityInfo.exported) return null;
            return target;
        } catch (java.net.URISyntaxException | IllegalArgumentException ignored) {
            return null;
        }
    }

    private static Uri imageUri(String value) {
        if (value == null || value.isEmpty()) return null;
        Uri uri = Uri.parse(value);
        String scheme = uri.getScheme();
        return "https".equals(scheme) || "content".equals(scheme) || "android.resource".equals(scheme) ? uri : null;
    }

    static Bitmap artwork(Context context, Card card, boolean large) {
        Uri first = card.thumbnail;
        Uri second = card.poster;
        Bitmap result = loadBitmap(context, first, large);
        return result != null || java.util.Objects.equals(first, second) ? result : loadBitmap(context, second, large);
    }

    static Bitmap loadBitmap(Context context, Uri uri, boolean large) {
        // Large images belong to Featured. Recheck before fallback requests if switched off mid-load.
        if (uri == null || (large && !TvPreviewSettings.featured(context))) return null;
        HttpURLConnection connection = null;
        try {
            InputStream stream;
            if ("https".equals(uri.getScheme())) {
                if (uri.getUserInfo() != null || uri.getHost() == null) return null;
                connection = (HttpURLConnection) new URL(uri.toString()).openConnection();
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(3500);
                connection.setReadTimeout(3500);
                if (connection.getResponseCode() != 200) return null;
                stream = connection.getInputStream();
            } else {
                stream = context.getContentResolver().openInputStream(uri);
            }
            try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                if (in == null) return null;
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (out.size() + n > 4 * 1024 * 1024) return null;
                    out.write(buffer, 0, n);
                }
                byte[] bytes = out.toByteArray();
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                if (options.outWidth < 1 || options.outHeight < 1 || options.outWidth > 8192
                        || options.outHeight > 8192) return null;
                options.inJustDecodeBounds = false;
                options.inSampleSize = 1;
                int bound = large ? 1920 : 400;
                while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > bound * 2) {
                    options.inSampleSize *= 2;
                }
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            }
        } catch (IOException | RuntimeException ignored) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
