package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** An artwork lookup by Netflix title ID. The TV provider remains the source of cards and links. */
final class ThiraiBackdrops {
    private static final String CATALOGUE = "https://thirai-movies.vercel.app/api/catalogue";
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private Map<String, Uri> backdrops = Collections.emptyMap();
    private long nextFetch;

    Bitmap artwork(Context context, TvHomeCards.Card card) {
        String id = netflixId(card.open.getData());
        if (id == null) return null;
        long now = SystemClock.elapsedRealtime();
        if (now >= nextFetch) {
            try {
                backdrops = fetch();
                nextFetch = now + TimeUnit.HOURS.toMillis(1);
            } catch (IOException | JSONException ignored) {
                nextFetch = now + TimeUnit.MINUTES.toMillis(5);
            }
        }
        Bitmap image = TvHomeCards.loadBitmap(context, backdrops.get(id), true);
        return image != null && image.getWidth() >= 1200
                && image.getWidth() * 9 >= image.getHeight() * 15 ? image : null;
    }

    private static Map<String, Uri> fetch() throws IOException, JSONException {
        HttpURLConnection connection = (HttpURLConnection) new URL(CATALOGUE).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(3500);
        connection.setReadTimeout(3500);
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK
                    || connection.getContentLength() > MAX_BYTES) throw new IOException("Catalogue unavailable");
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                for (int count; (count = input.read(buffer)) != -1;) {
                    if (bytes.size() + count > MAX_BYTES) throw new IOException("Catalogue too large");
                    bytes.write(buffer, 0, count);
                }
                JSONArray movies = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8))
                        .getJSONArray("movies");
                return index(movies);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static Map<String, Uri> index(JSONArray movies) {
        Map<String, Uri> results = new HashMap<>();
        for (int i = 0; i < movies.length(); i++) {
            JSONObject movie = movies.optJSONObject(i);
            if (movie == null) continue;
            Uri backdrop = Uri.parse(movie.optString("backdrop"));
            if (!"https".equals(backdrop.getScheme()) || !"cdn.movieofthenight.com".equals(backdrop.getHost())
                    || backdrop.getUserInfo() != null || (backdrop.getPort() != -1 && backdrop.getPort() != 443)) continue;
            String path = backdrop.getPath();
            if (path == null || !path.matches("/show/[0-9]+/backdrop/horizontal/[0-9]+\\.jpg")) continue;
            JSONArray offers = movie.optJSONArray("offers");
            for (int j = 0; offers != null && j < offers.length(); j++) {
                JSONObject offer = offers.optJSONObject(j);
                if (offer == null || !"netflix".equals(offer.optString("platform"))) continue;
                String id = netflixId(Uri.parse(offer.optString("link")));
                if (id != null) results.putIfAbsent(id, backdrop);
            }
        }
        return results;
    }

    private static String netflixId(Uri uri) {
        if (uri == null || uri.getUserInfo() != null
                || (!"https".equals(uri.getScheme()) && !"http".equals(uri.getScheme()))) return null;
        String host = uri.getHost();
        if (!"www.netflix.com".equals(host) && !"netflix.com".equals(host)) return null;
        String path = uri.getPath();
        if (path == null || !path.matches("/(?:title|watch)/[0-9]+/?")) return null;
        return uri.getLastPathSegment();
    }
}
