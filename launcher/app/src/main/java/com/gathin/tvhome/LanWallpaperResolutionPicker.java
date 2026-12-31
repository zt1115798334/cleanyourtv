package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Resolution dropdown for the LAN wallpaper dialog; isolated so upstream settings code stays untouched. */
final class LanWallpaperResolutionPicker {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int MAX_MANIFEST_BYTES = 2 * 1024 * 1024;

    private LanWallpaperResolutionPicker() {}

    private static final class State {
        String[] keys;
        String[] labels;
        String selectedKey;
        boolean syncing;
    }

    static View create(Context context, EditText address) {
        float density = context.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = new TextView(context);
        label.setText(R.string.lan_resolution_label);
        label.setTextColor(Color.WHITE);
        label.setTextSize(14);
        label.setPadding(0, 0, Math.round(10 * density), 0);
        box.addView(label);

        String allLabel = context.getString(R.string.lan_resolution_all);
        Spinner spinner = new Spinner(context);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                context, android.R.layout.simple_spinner_item, new ArrayList<String>());
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        box.addView(spinner, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        State state = new State();
        state.selectedKey = LanWallpaperResolution.resolveKey(address.getText().toString());
        setOptions(adapter, spinner, state, LanWallpaperResolution.fallbackOptions(allLabel));

        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (state.syncing || position < 0 || position >= state.keys.length) return;
                state.selectedKey = state.keys[position];
                state.syncing = true;
                try {
                    String updated = LanWallpaperResolution.apply(address.getText().toString(), state.selectedKey);
                    address.setText(updated);
                    address.setSelection(updated.length());
                } finally { state.syncing = false; }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        // Manual edits of ?width=&height= in the address field keep the dropdown in sync.
        address.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (state.syncing) return;
                String parsed = LanWallpaperResolution.parseKey(s.toString());
                if (parsed == null) return; // untouched root address keeps the current (4K) default
                state.selectedKey = parsed;
                for (int i = 0; i < state.keys.length; i++) {
                    if (state.keys[i].equals(parsed)) {
                        select(spinner, state, i);
                        return;
                    }
                }
                List<LanWallpaperResolution.Option> extended =
                        new ArrayList<>(LanWallpaperResolution.fallbackOptions(allLabel));
                extended.add(new LanWallpaperResolution.Option(parsed, parsed.replace('x', '×')));
                setOptions(adapter, spinner, state, extended);
            }
        });

        final String base = address.getText().toString().trim();
        if (!base.isEmpty()) {
            new Thread(() -> {
                try {
                    List<LanWallpaperResolution.Option> fetched = fetchOptions(base, allLabel);
                    if (fetched.isEmpty()) return;
                    MAIN.post(() -> {
                        if (!spinner.isAttachedToWindow()) return;
                        String key = state.selectedKey;
                        boolean found = false;
                        for (LanWallpaperResolution.Option option : fetched) {
                            if (option.key.equals(key)) { found = true; break; }
                        }
                        if (!found && !LanWallpaperResolution.ALL.equals(key)) {
                            int[] dims = LanWallpaperResolution.parseDimensions(key);
                            fetched.add(dims == null
                                    ? new LanWallpaperResolution.Option(key, key.replace('x', '×'))
                                    : new LanWallpaperResolution.Option(key,
                                            LanWallpaperResolution.resolutionLabel(dims[0], dims[1], 0)));
                        }
                        setOptions(adapter, spinner, state, fetched);
                    });
                } catch (Exception ignored) {
                    // Offline or unreachable server: keep the generic fallback options.
                }
            }, "lan-wallpaper-resolutions").start();
        }
        return box;
    }

    private static void setOptions(ArrayAdapter<String> adapter, Spinner spinner, State state,
                                   List<LanWallpaperResolution.Option> options) {
        String[] keys = new String[options.size()];
        String[] labels = new String[options.size()];
        int selection = 0;
        for (int i = 0; i < options.size(); i++) {
            keys[i] = options.get(i).key;
            labels[i] = options.get(i).label;
            if (keys[i].equals(state.selectedKey)) selection = i;
        }
        state.keys = keys;
        state.labels = labels;
        state.syncing = true;
        try {
            adapter.clear();
            for (String text : labels) adapter.add(text);
            spinner.setSelection(selection, false);
        } finally { state.syncing = false; }
    }

    private static void select(Spinner spinner, State state, int index) {
        state.syncing = true;
        try { spinner.setSelection(index, false); } finally { state.syncing = false; }
    }

    /** Mirrors the server gallery's resolution filter: count items per exact WxH from the unfiltered manifest. */
    private static List<LanWallpaperResolution.Option> fetchOptions(String base, String allLabel) throws Exception {
        String manifest = LanWallpaperResolution.manifestUrlWithoutResolution(base);
        URL url = new URL(manifest);
        requireLan(url);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(10000);
        connection.setInstanceFollowRedirects(false);
        try {
            int code = connection.getResponseCode();
            if (code != 200) throw new IllegalStateException("Manifest HTTP " + code);
            byte[] bytes;
            try (InputStream in = connection.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int n, total = 0;
                while ((n = in.read(buffer)) != -1) {
                    total += n;
                    if (total > MAX_MANIFEST_BYTES) throw new IllegalArgumentException("Manifest too large");
                    out.write(buffer, 0, n);
                }
                bytes = out.toByteArray();
            }
            JSONObject manifestJson = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            JSONArray items = manifestJson.optJSONArray("items");
            if (items == null) return new ArrayList<>();
            Map<String, int[]> counts = new LinkedHashMap<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                int w = item.optInt("width", 0), h = item.optInt("height", 0);
                if (w <= 0 || h <= 0) continue;
                String key = w + "x" + h;
                int[] entry = counts.get(key);
                if (entry == null) counts.put(key, new int[]{w, h, 1});
                else entry[2]++;
            }
            List<Map.Entry<String, int[]>> sorted = new ArrayList<>(counts.entrySet());
            sorted.sort((a, b) -> {
                long areaA = (long) a.getValue()[0] * a.getValue()[1];
                long areaB = (long) b.getValue()[0] * b.getValue()[1];
                return Long.compare(areaB, areaA);
            });
            List<LanWallpaperResolution.Option> result = new ArrayList<>();
            result.add(new LanWallpaperResolution.Option(LanWallpaperResolution.ALL, allLabel));
            // Pin the 4K default right under "All resolutions" so it is always one click away.
            int[] fourK = counts.get(LanWallpaperResolution.DEFAULT_KEY);
            result.add(new LanWallpaperResolution.Option(LanWallpaperResolution.DEFAULT_KEY,
                    LanWallpaperResolution.resolutionLabel(3840, 2160, fourK == null ? 0 : fourK[2])));
            for (Map.Entry<String, int[]> entry : sorted) {
                if (LanWallpaperResolution.DEFAULT_KEY.equals(entry.getKey())) continue;
                int[] dims = entry.getValue();
                result.add(new LanWallpaperResolution.Option(entry.getKey(),
                        LanWallpaperResolution.resolutionLabel(dims[0], dims[1], dims[2])));
            }
            return result;
        } finally { connection.disconnect(); }
    }

    /** Same LAN-only guard as LanWallpaperSync: private IPv4 or .local only. */
    private static void requireLan(URL url) throws Exception {
        String host = url.getHost();
        InetAddress[] addresses = InetAddress.getAllByName(host);
        boolean allowed = addresses.length > 0 && (host.endsWith(".local") || host.matches("[0-9.]+"));
        for (InetAddress address : addresses) {
            boolean privateAddress = false;
            if (address instanceof Inet4Address) {
                byte[] b = address.getAddress();
                int b0 = b[0] & 255, b1 = b[1] & 255;
                privateAddress = (b0 == 10) || (b0 == 192 && b1 == 168)
                        || (b0 == 172 && b1 >= 16 && b1 <= 31);
            }
            allowed &= privateAddress;
        }
        if (!allowed) throw new IllegalArgumentException("Server must resolve only to private LAN IPv4 addresses");
    }
}
