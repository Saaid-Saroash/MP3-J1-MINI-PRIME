package com.saaid.mp3player;

import android.Manifest;
import android.app.Activity;
import android.content.ContentUris;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Locale;

/** A small, offline music player built only with Android framework APIs. */
public class MainActivity extends Activity {
    private static final int REQUEST_STORAGE = 41;
    private static final int BG = Color.rgb(11, 15, 23);
    private static final int PANEL = Color.rgb(24, 34, 48);
    private static final int TEXT = Color.rgb(239, 244, 249);
    private static final int MUTED = Color.rgb(151, 166, 181);
    private static final int ACCENT = Color.rgb(89, 214, 199);

    private final ArrayList<Track> tracks = new ArrayList<>();
    private final Handler handler = new Handler();
    private MediaPlayer player;
    private int currentIndex = -1;
    private boolean userSeeking;

    private TextView titleView;
    private TextView artistView;
    private TextView elapsedView;
    private TextView durationView;
    private TextView playButton;
    private SeekBar seekBar;
    private ListView songList;
    private TrackAdapter adapter;

    private final Runnable progressUpdater = new Runnable() {
        @Override
        public void run() {
            if (player != null) {
                try {
                    if (!userSeeking) {
                        int duration = player.getDuration();
                        int position = player.getCurrentPosition();
                        if (duration > 0) {
                            seekBar.setMax(duration);
                            seekBar.setProgress(position);
                            durationView.setText(formatTime(duration));
                            elapsedView.setText(formatTime(position));
                        }
                    }
                } catch (IllegalStateException ignored) {
                    // The player may be releasing while the activity is closing.
                }
            }
            handler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        setContentView(createInterface());
        handler.post(progressUpdater);
        checkStoragePermission();
    }

    private View createInterface() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(16), dp(12), dp(16), dp(8));

        TextView appTitle = text("MP3 PLAYER", 20, TEXT, true);
        appTitle.setLetterSpacing(0.08f);
        root.addView(appTitle, new LinearLayout.LayoutParams(-1, dp(30)));

        TextView tagline = text("OFFLINE MUSIC · YOUR LIBRARY", 10, MUTED, true);
        tagline.setLetterSpacing(0.12f);
        root.addView(tagline, new LinearLayout.LayoutParams(-1, dp(22)));

        LinearLayout playerCard = new LinearLayout(this);
        playerCard.setOrientation(LinearLayout.VERTICAL);
        playerCard.setGravity(Gravity.CENTER_HORIZONTAL);
        playerCard.setPadding(dp(14), dp(14), dp(14), dp(10));
        playerCard.setBackgroundColor(PANEL);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, dp(206));
        cardParams.topMargin = dp(8);
        root.addView(playerCard, cardParams);

        TextView nowPlaying = text("NOW PLAYING", 10, ACCENT, true);
        nowPlaying.setLetterSpacing(0.12f);
        playerCard.addView(nowPlaying, new LinearLayout.LayoutParams(-1, dp(20)));

        titleView = text("Choose a song", 17, TEXT, true);
        titleView.setGravity(Gravity.CENTER);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, dp(30));
        titleParams.topMargin = dp(8);
        playerCard.addView(titleView, titleParams);

        artistView = text("Your music will appear below", 12, MUTED, false);
        artistView.setGravity(Gravity.CENTER);
        artistView.setSingleLine(true);
        artistView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        playerCard.addView(artistView, new LinearLayout.LayoutParams(-1, dp(22)));

        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setProgress(0);
        seekBar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        seekBar.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        LinearLayout.LayoutParams seekParams = new LinearLayout.LayoutParams(-1, dp(32));
        seekParams.topMargin = dp(4);
        playerCard.addView(seekBar, seekParams);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && player != null) elapsedView.setText(formatTime(progress));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { userSeeking = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (player != null) {
                    try { player.seekTo(bar.getProgress()); } catch (IllegalStateException ignored) { }
                }
                userSeeking = false;
            }
        });

        LinearLayout times = new LinearLayout(this);
        times.setOrientation(LinearLayout.HORIZONTAL);
        times.setGravity(Gravity.CENTER_VERTICAL);
        elapsedView = text("0:00", 10, MUTED, false);
        durationView = text("0:00", 10, MUTED, false);
        times.addView(elapsedView, new LinearLayout.LayoutParams(0, dp(18), 1));
        durationView.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        times.addView(durationView, new LinearLayout.LayoutParams(0, dp(18), 1));
        playerCard.addView(times);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams controlsParams = new LinearLayout.LayoutParams(-1, dp(44));
        controlsParams.topMargin = dp(4);
        playerCard.addView(controls, controlsParams);

        Button previous = controlButton("PREV");
        playButton = text("PLAY", 14, BG, true);
        playButton.setGravity(Gravity.CENTER);
        playButton.setBackgroundColor(ACCENT);
        playButton.setPadding(dp(22), 0, dp(22), 0);
        playButton.setOnClickListener(v -> togglePlayback());
        Button next = controlButton("NEXT");
        controls.addView(previous, new LinearLayout.LayoutParams(dp(82), dp(38)));
        LinearLayout.LayoutParams playParams = new LinearLayout.LayoutParams(dp(104), dp(38));
        playParams.leftMargin = dp(12);
        playParams.rightMargin = dp(12);
        controls.addView(playButton, playParams);
        controls.addView(next, new LinearLayout.LayoutParams(dp(82), dp(38)));
        previous.setOnClickListener(v -> playPrevious());
        next.setOnClickListener(v -> playNext());

        TextView libraryTitle = text("YOUR LIBRARY", 12, TEXT, true);
        libraryTitle.setLetterSpacing(0.1f);
        LinearLayout.LayoutParams libraryParams = new LinearLayout.LayoutParams(-1, dp(34));
        libraryParams.topMargin = dp(10);
        root.addView(libraryTitle, libraryParams);

        FrameLayout listFrame = new FrameLayout(this);
        LinearLayout.LayoutParams frameParams = new LinearLayout.LayoutParams(-1, 0, 1);
        root.addView(listFrame, frameParams);

        ListView songList = new ListView(this);
        songList.setDividerHeight(dp(1));
        songList.setDivider(new android.graphics.drawable.ColorDrawable(Color.rgb(33, 45, 59)));
        songList.setCacheColorHint(Color.TRANSPARENT);
        songList.setBackgroundColor(BG);
        songList.setSelector(android.R.color.transparent);
        adapter = new TrackAdapter();
        songList.setAdapter(adapter);
        listFrame.addView(songList, new FrameLayout.LayoutParams(-1, -1));

        TextView empty = text("No music found.\nAdd songs to the Music folder, then reopen the app.", 13, MUTED, false);
        empty.setGravity(Gravity.CENTER);
        listFrame.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        songList.setEmptyView(empty);

        songList.setOnItemClickListener((parent, view, position, id) -> playTrack(position));
        return root;
    }

    private Button controlButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        button.setTextColor(TEXT);
        button.setAllCaps(false);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setPadding(0, 0, 0, 0);
        button.setBackgroundColor(Color.rgb(39, 53, 69));
        return button;
    }

    private TextView text(String value, int sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private void checkStoragePermission() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQUEST_STORAGE);
        } else {
            loadTracks();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                loadTracks();
            } else {
                Toast.makeText(this, "Storage permission is needed to read your music.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void loadTracks() {
        tracks.clear();
        Uri collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] projection = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION
        };
        String selection = MediaStore.Audio.Media.IS_MUSIC + " != 0 AND "
                + MediaStore.Audio.Media.DURATION + " > 0";
        String sortOrder = MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC";

        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(collection, projection, selection, null, sortOrder);
            if (cursor != null) {
                int idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
                int titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE);
                int artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST);
                int durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION);
                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idColumn);
                    String title = cursor.getString(titleColumn);
                    String artist = cursor.getString(artistColumn);
                    long duration = cursor.getLong(durationColumn);
                    Uri songUri = ContentUris.withAppendedId(collection, id);
                    tracks.add(new Track(songUri, safe(title, "Unknown track"), safe(artist, "Unknown artist"), duration));
                }
            }
        } catch (SecurityException e) {
            Toast.makeText(this, "Storage permission was not granted.", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't scan music on this device.", Toast.LENGTH_SHORT).show();
        } finally {
            if (cursor != null) cursor.close();
        }
        adapter.notifyDataSetChanged();
    }

    private String safe(String value, String fallback) {
        if (value == null || value.trim().length() == 0 || "<unknown>".equalsIgnoreCase(value)) return fallback;
        return value.trim();
    }

    private void playTrack(int index) {
        if (index < 0 || index >= tracks.size()) return;
        releasePlayer();
        currentIndex = index;
        Track track = tracks.get(index);
        titleView.setText(track.title);
        artistView.setText(track.artist);
        seekBar.setProgress(0);
        elapsedView.setText("0:00");
        durationView.setText(formatTime((int) track.duration));

        try {
            player = MediaPlayer.create(this, track.uri);
            if (player == null) {
                Toast.makeText(this, "This audio file couldn't be opened.", Toast.LENGTH_SHORT).show();
                playButton.setText("PLAY");
                return;
            }
            player.setOnCompletionListener(mp -> playNext());
            player.start();
            playButton.setText("PAUSE");
            adapter.notifyDataSetChanged();
        } catch (Exception e) {
            releasePlayer();
            playButton.setText("PLAY");
            Toast.makeText(this, "Playback failed for this track.", Toast.LENGTH_SHORT).show();
        }
    }

    private void togglePlayback() {
        if (player == null) {
            if (currentIndex >= 0 && currentIndex < tracks.size()) playTrack(currentIndex);
            else if (!tracks.isEmpty()) playTrack(0);
            else Toast.makeText(this, "Add music to your Music folder first.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (player.isPlaying()) {
                player.pause();
                playButton.setText("PLAY");
            } else {
                player.start();
                playButton.setText("PAUSE");
            }
        } catch (IllegalStateException e) {
            playButton.setText("PLAY");
        }
    }

    private void playNext() {
        if (tracks.isEmpty()) return;
        playTrack(currentIndex < 0 ? 0 : (currentIndex + 1) % tracks.size());
    }

    private void playPrevious() {
        if (tracks.isEmpty()) return;
        if (player != null) {
            try {
                if (player.getCurrentPosition() > 3000) {
                    player.seekTo(0);
                    return;
                }
            } catch (IllegalStateException ignored) { }
        }
        int next = currentIndex <= 0 ? tracks.size() - 1 : currentIndex - 1;
        playTrack(next);
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.setOnCompletionListener(null); player.reset(); } catch (Exception ignored) { }
            try { player.release(); } catch (Exception ignored) { }
            player = null;
        }
        if (playButton != null) playButton.setText("PLAY");
    }

    private String formatTime(int milliseconds) {
        int seconds = Math.max(0, milliseconds / 1000);
        return String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(progressUpdater);
        releasePlayer();
        super.onDestroy();
    }

    private static class Track {
        final Uri uri;
        final String title;
        final String artist;
        final long duration;

        Track(Uri uri, String title, String artist, long duration) {
            this.uri = uri;
            this.title = title;
            this.artist = artist;
            this.duration = duration;
        }
    }

    private class TrackAdapter extends ArrayAdapter<Track> {
        TrackAdapter() { super(MainActivity.this, android.R.layout.simple_list_item_2, tracks); }

        @Override
        public View getView(int position, View convertView, android.view.ViewGroup parent) {
            LinearLayout row;
            TextView trackTitle;
            TextView trackArtist;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
                trackTitle = (TextView) row.getChildAt(0);
                trackArtist = (TextView) row.getChildAt(1);
            } else {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(10), dp(9), dp(10), dp(9));
                trackTitle = text("", 13, TEXT, true);
                trackArtist = text("", 11, MUTED, false);
                row.addView(trackTitle, new LinearLayout.LayoutParams(-1, dp(22)));
                row.addView(trackArtist, new LinearLayout.LayoutParams(-1, dp(19)));
            }
            Track track = tracks.get(position);
            trackTitle.setText((position == currentIndex ? "▶  " : "") + track.title);
            trackTitle.setTextColor(position == currentIndex ? ACCENT : TEXT);
            trackArtist.setText(track.artist + "  ·  " + formatTime((int) track.duration));
            return row;
        }
    }
}
