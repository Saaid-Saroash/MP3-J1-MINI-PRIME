package com.saaid.mp3player;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentUris;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.MediaMetadataRetriever;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.content.Intent;
import android.media.audiofx.Equalizer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Lightweight offline player for small Android 6 phones.
 * Uses framework widgets and audio APIs only. No third-party libraries.
 */
public class MainActivity extends Activity {
    private static final int REQUEST_STORAGE = 41;
    private static final int PAGE_LIBRARY = 0;
    private static final int PAGE_PLAYER = 1;
    private static final int PAGE_EQUALIZER = 2;
    private static final int FILTER_ALL = 0;
    private static final int FILTER_FAVOURITES = 1;
    private static final int FILTER_RECENT = 2;
    private static final int CATEGORY_SONGS = 0;
    private static final int CATEGORY_ARTISTS = 1;
    private static final int CATEGORY_ALBUMS = 2;

    private static final int MEDIA_NOTIFICATION_ID = 73;
    private static final String MEDIA_CHANNEL_ID = "aura_music_controls";
    private static final String ACTION_NOTIFICATION_OPEN_PLAYER = "com.saaid.mp3player.NOTIFICATION_OPEN_PLAYER";
    private static final String ACTION_NOTIFICATION_PLAY_PAUSE = "com.saaid.mp3player.NOTIFICATION_PLAY_PAUSE";
    private static final String ACTION_NOTIFICATION_NEXT = "com.saaid.mp3player.NOTIFICATION_NEXT";
    private static final String ACTION_NOTIFICATION_PREVIOUS = "com.saaid.mp3player.NOTIFICATION_PREVIOUS";

    private static final int BG = Color.rgb(15, 19, 31);
    private static final int PANEL_TOP = Color.rgb(43, 55, 82);
    private static final int PANEL_BOTTOM = Color.rgb(27, 37, 58);
    private static final int PANEL_DARK = Color.rgb(20, 28, 44);
    private static final int TEXT = Color.rgb(242, 245, 250);
    private static final int MUTED = Color.rgb(155, 169, 190);
    private static final int ACCENT = Color.rgb(107, 220, 211);
    private static final int PURPLE = Color.rgb(139, 133, 224);
    private static final int LINE = Color.rgb(64, 78, 108);

    private final ArrayList<Track> tracks = new ArrayList<>();
    private final ArrayList<Long> recentIds = new ArrayList<>();
    private final Set<Long> favouriteIds = new HashSet<>();
    private final Handler handler = new Handler();

    private SharedPreferences preferences;
    private MediaPlayer player;
    private Equalizer equalizer;
    private MediaSession mediaSession;
    private NotificationManager notificationManager;
    private Bitmap currentArtwork;

    private int currentIndex = -1;
    private int activePage = PAGE_LIBRARY;
    private int quickFilter = FILTER_ALL;
    private int libraryCategory = CATEGORY_SONGS;
    private String searchQuery = "";
    private boolean userSeeking;
    private boolean equalizerEnabled = true;
    private short equalizerMin;
    private short equalizerMax;
    private short equalizerBandCount;
    private int selectedPreset = -1;

    private FrameLayout contentHost;
    private TextView[] navItems;
    private TextView playerTitle;
    private TextView playerArtist;
    private TextView elapsedView;
    private TextView durationView;
    private TextView playPauseButton;
    private TextView favouriteButton;
    private SeekBar playerSeekBar;
    private ImageView artworkView;
    private TextView artworkFallback;
    private TextView equalizerStatus;
    private TextView equalizerToggle;
    private LinearLayout equalizerBands;
    private LinearLayout presetContainer;
    private ListView libraryList;
    private LibraryAdapter libraryAdapter;

    private final Runnable progressUpdater = new Runnable() {
        @Override
        public void run() {
            if (player != null && playerSeekBar != null && !userSeeking) {
                try {
                    int duration = player.getDuration();
                    int position = player.getCurrentPosition();
                    if (duration > 0) {
                        playerSeekBar.setMax(duration);
                        playerSeekBar.setProgress(position);
                        if (elapsedView != null) elapsedView.setText(formatTime(position));
                        if (durationView != null) durationView.setText(formatTime(duration));
                    }
                } catch (IllegalStateException ignored) {
                    // The player may be transitioning between tracks.
                }
            }
            if (mediaSession != null && player != null) updateMediaSessionStateOnly();
            handler.postDelayed(this, 600);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);

        preferences = getSharedPreferences("player_settings", MODE_PRIVATE);
        loadSavedLists();
        setContentView(createRoot());
        showPage(PAGE_LIBRARY);
        createMediaSession();
        handleNotificationAction(getIntent() == null ? null : getIntent().getAction());
        handler.post(progressUpdater);
        checkStoragePermission();
    }

    private void createMediaSession() {
        notificationManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    MEDIA_CHANNEL_ID, "Music playback", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Playback controls for Aura music player");
            channel.setShowBadge(false);
            channel.setSound(null, null);
            notificationManager.createNotificationChannel(channel);
        }

        mediaSession = new MediaSession(this, "AuraMusic");
        mediaSession.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() {
                if (player == null && !tracks.isEmpty()) playTrack(currentIndex < 0 ? 0 : currentIndex);
                else if (player != null && !isPlaying()) togglePlayback();
            }
            @Override public void onPause() {
                if (player != null && isPlaying()) togglePlayback();
            }
            @Override public void onSkipToNext() { playNext(); }
            @Override public void onSkipToPrevious() { playPrevious(); }
            @Override public void onSeekTo(long position) {
                if (player != null) {
                    try { player.seekTo((int) position); } catch (IllegalStateException ignored) { }
                    updateMediaSession();
                }
            }
        });
    }

    private void handleNotificationAction(String action) {
        if (action == null) return;
        if (ACTION_NOTIFICATION_OPEN_PLAYER.equals(action)) {
            showPage(PAGE_PLAYER);
            return;
        } else if (ACTION_NOTIFICATION_PLAY_PAUSE.equals(action)) {
            togglePlayback();
        } else if (ACTION_NOTIFICATION_NEXT.equals(action)) {
            playNext();
        } else if (ACTION_NOTIFICATION_PREVIOUS.equals(action)) {
            playPrevious();
        }
        showPage(PAGE_PLAYER);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleNotificationAction(intent == null ? null : intent.getAction());
    }

    private PendingIntent notificationPendingIntent(String action, int requestCode) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.setAction(action);
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(this, requestCode, intent, flags);
    }

    private void updateMediaSessionStateOnly() {
        if (mediaSession == null || player == null || currentTrack() == null) return;
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO;
        long position = 0;
        try { position = player.getCurrentPosition(); } catch (IllegalStateException ignored) { }
        mediaSession.setPlaybackState(new PlaybackState.Builder()
                .setActions(actions)
                .setState(isPlaying() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        position, isPlaying() ? 1.0f : 0.0f)
                .build());
    }

    private void updateMediaSession() {
        if (mediaSession == null) return;
        Track track = currentTrack();
        if (track == null) {
            mediaSession.setActive(false);
            if (notificationManager != null) notificationManager.cancel(MEDIA_NOTIFICATION_ID);
            return;
        }

        android.media.MediaMetadata metadata = new android.media.MediaMetadata.Builder()
                .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, track.title)
                .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, track.artist)
                .putString(android.media.MediaMetadata.METADATA_KEY_ALBUM, track.album)
                .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, track.duration)
                .build();
        mediaSession.setMetadata(metadata);

        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO;
        int state = isPlaying() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        long position = 0;
        if (player != null) {
            try { position = player.getCurrentPosition(); } catch (IllegalStateException ignored) { }
        }
        PlaybackState playbackState = new PlaybackState.Builder()
                .setActions(actions)
                .setState(state, position, isPlaying() ? 1.0f : 0.0f)
                .build();
        mediaSession.setPlaybackState(playbackState);
        mediaSession.setActive(true);
        updatePlaybackNotification();
    }

    private void updatePlaybackNotification() {
        if (notificationManager == null || mediaSession == null) return;
        Track track = currentTrack();
        if (track == null) {
            notificationManager.cancel(MEDIA_NOTIFICATION_ID);
            return;
        }

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            builder = new Notification.Builder(this, MEDIA_CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        String detail = track.artist;
        if (track.album != null && track.album.length() > 0) detail += " · " + track.album;
        Notification.MediaStyle style = new Notification.MediaStyle()
                .setMediaSession(mediaSession.getSessionToken())
                .setShowActionsInCompactView(0, 1, 2);

        builder.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(track.title)
                .setContentText(detail)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setOngoing(isPlaying())
                .setAutoCancel(false)
                .setContentIntent(notificationPendingIntent(ACTION_NOTIFICATION_OPEN_PLAYER, 7300))
                .setStyle(style)
                .addAction(android.R.drawable.ic_media_previous, "Previous",
                        notificationPendingIntent(ACTION_NOTIFICATION_PREVIOUS, 7301))
                .addAction(isPlaying() ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        isPlaying() ? "Pause" : "Play",
                        notificationPendingIntent(ACTION_NOTIFICATION_PLAY_PAUSE, 7302))
                .addAction(android.R.drawable.ic_media_next, "Next",
                        notificationPendingIntent(ACTION_NOTIFICATION_NEXT, 7303));

        notificationManager.notify(MEDIA_NOTIFICATION_ID, builder.build());
    }

    private View createRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(10), dp(7), dp(10), dp(6));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), 0, dp(4), 0);
        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(-1, dp(43));
        root.addView(header, headerParams);

        TextView logo = text("♫", 23, ACCENT, true);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(round(PANEL_TOP, dp(13), LINE));
        header.addView(logo, new LinearLayout.LayoutParams(dp(38), dp(36)));

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setPadding(dp(9), 0, 0, 0);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));

        TextView brandName = text("AURA", 16, TEXT, true);
        brandName.setLetterSpacing(0.14f);
        brand.addView(brandName);
        TextView brandTag = text("LIGHTWEIGHT MUSIC", 8, MUTED, true);
        brandTag.setLetterSpacing(0.12f);
        brand.addView(brandTag);

        TextView offline = text("● OFFLINE", 9, ACCENT, true);
        offline.setPadding(dp(9), dp(6), dp(9), dp(6));
        offline.setBackground(round(PANEL_DARK, dp(12), LINE));
        header.addView(offline);

        contentHost = new FrameLayout(this);
        LinearLayout.LayoutParams contentParams = new LinearLayout.LayoutParams(-1, 0, 1);
        contentParams.topMargin = dp(4);
        contentParams.bottomMargin = dp(5);
        root.addView(contentHost, contentParams);

        LinearLayout navigation = new LinearLayout(this);
        navigation.setOrientation(LinearLayout.HORIZONTAL);
        navigation.setPadding(dp(4), dp(4), dp(4), dp(4));
        navigation.setBackground(round(PANEL_DARK, dp(17), LINE));
        root.addView(navigation, new LinearLayout.LayoutParams(-1, dp(52)));

        navItems = new TextView[3];
        String[] labels = {"LIBRARY", "PLAYER", "EQUALIZER"};
        String[] symbols = {"▤", "♫", "☷"};
        for (int i = 0; i < labels.length; i++) {
            final int page = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            TextView nav = text(symbols[i] + "  " + labels[i], 9, MUTED, true);
            nav.setGravity(Gravity.CENTER);
            nav.setPadding(dp(2), dp(7), dp(2), dp(7));
            nav.setBackground(round(Color.TRANSPARENT, dp(12), Color.TRANSPARENT));
            item.addView(nav, new LinearLayout.LayoutParams(-1, -1));
            item.setOnClickListener(v -> showPage(page));
            navigation.addView(item, new LinearLayout.LayoutParams(0, -1, 1));
            navItems[i] = nav;
        }
        return root;
    }

    private void showPage(int page) {
        activePage = page;
        contentHost.removeAllViews();
        if (page == PAGE_LIBRARY) {
            contentHost.addView(createLibraryPage());
        } else if (page == PAGE_PLAYER) {
            contentHost.addView(createPlayerPage());
        } else {
            contentHost.addView(createEqualizerPage());
        }
        updateNavigation();
    }

    private void updateNavigation() {
        if (navItems == null) return;
        for (int i = 0; i < navItems.length; i++) {
            boolean selected = i == activePage;
            navItems[i].setTextColor(selected ? ACCENT : MUTED);
            navItems[i].setBackground(round(selected ? PANEL_TOP : Color.TRANSPARENT,
                    dp(12), selected ? LINE : Color.TRANSPARENT));
        }
    }

    private View createLibraryPage() {
        LinearLayout page = pageColumn();
        TextView heading = text("YOUR MUSIC", 17, TEXT, true);
        heading.setLetterSpacing(0.08f);
        page.addView(heading, new LinearLayout.LayoutParams(-1, dp(27)));
        TextView subheading = text("Small, simple and stored on your phone", 10, MUTED, false);
        page.addView(subheading, new LinearLayout.LayoutParams(-1, dp(19)));

        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        search.setTextColor(TEXT);
        search.setHintTextColor(MUTED);
        search.setHint("⌕   Search songs, artists, albums");
        search.setPadding(dp(12), 0, dp(12), 0);
        search.setBackground(round(PANEL_DARK, dp(13), LINE));
        search.setText(searchQuery);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, dp(40));
        searchParams.topMargin = dp(8);
        page.addView(search, searchParams);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s.toString().trim().toLowerCase(Locale.getDefault());
                refreshLibraryEntries();
            }
            @Override public void afterTextChanged(Editable s) { }
        });

        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams quickParams = new LinearLayout.LayoutParams(-1, dp(39));
        quickParams.topMargin = dp(7);
        page.addView(quickRow, quickParams);
        addQuickFilter(quickRow, "ALL MUSIC", FILTER_ALL);
        addQuickFilter(quickRow, "FAVOURITES", FILTER_FAVOURITES);
        addQuickFilter(quickRow, "RECENT", FILTER_RECENT);

        LinearLayout categoryRow = new LinearLayout(this);
        categoryRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams categoryParams = new LinearLayout.LayoutParams(-1, dp(34));
        categoryParams.topMargin = dp(7);
        page.addView(categoryRow, categoryParams);
        addCategory(categoryRow, "Songs", CATEGORY_SONGS);
        addCategory(categoryRow, "Artists", CATEGORY_ARTISTS);
        addCategory(categoryRow, "Albums", CATEGORY_ALBUMS);

        TextView count = text("LIBRARY", 9, MUTED, true);
        count.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-1, dp(22));
        countParams.topMargin = dp(3);
        page.addView(count, countParams);

        FrameLayout listFrame = new FrameLayout(this);
        page.addView(listFrame, new LinearLayout.LayoutParams(-1, 0, 1));
        libraryList = new ListView(this);
        libraryList.setDivider(new android.graphics.drawable.ColorDrawable(LINE));
        libraryList.setDividerHeight(1);
        libraryList.setCacheColorHint(Color.TRANSPARENT);
        libraryList.setBackgroundColor(Color.TRANSPARENT);
        libraryList.setSelector(android.R.color.transparent);
        libraryList.setPadding(0, dp(2), 0, dp(2));
        libraryAdapter = new LibraryAdapter();
        libraryList.setAdapter(libraryAdapter);
        listFrame.addView(libraryList, new FrameLayout.LayoutParams(-1, -1));

        TextView empty = text("No tracks found.\nCopy MP3 files into the Music folder.", 12, MUTED, false);
        empty.setGravity(Gravity.CENTER);
        listFrame.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        libraryList.setEmptyView(empty);

        libraryList.setOnItemClickListener((parent, view, position, id) -> {
            LibraryEntry entry = libraryAdapter.getItem(position);
            if (entry == null) return;
            if (entry.group) {
                searchQuery = entry.title.toLowerCase(Locale.getDefault());
                libraryCategory = CATEGORY_SONGS;
                quickFilter = FILTER_ALL;
                showPage(PAGE_LIBRARY);
            } else {
                playTrack(entry.trackIndex);
                showPage(PAGE_PLAYER);
            }
        });
        refreshLibraryEntries();
        return page;
    }

    private void addQuickFilter(LinearLayout row, String label, int filter) {
        TextView chip = text(label, 8, quickFilter == filter ? ACCENT : MUTED, true);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setBackground(round(quickFilter == filter ? PANEL_TOP : PANEL_DARK,
                dp(10), quickFilter == filter ? ACCENT : LINE));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
        params.setMargins(dp(2), 0, dp(2), 0);
        row.addView(chip, params);
        chip.setOnClickListener(v -> {
            quickFilter = filter;
            showPage(PAGE_LIBRARY);
        });
    }

    private void addCategory(LinearLayout row, String label, int category) {
        TextView tab = text(label, 11, libraryCategory == category ? ACCENT : MUTED, true);
        tab.setGravity(Gravity.CENTER);
        row.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
        tab.setOnClickListener(v -> {
            libraryCategory = category;
            showPage(PAGE_LIBRARY);
        });
    }

    private void refreshLibraryEntries() {
        if (libraryAdapter == null) return;
        ArrayList<LibraryEntry> entries = new ArrayList<>();
        String query = searchQuery == null ? "" : searchQuery;
        if (libraryCategory == CATEGORY_SONGS) {
            for (int i = 0; i < tracks.size(); i++) {
                Track track = tracks.get(i);
                if (matchesFilter(track) && matchesQuery(track, query)) {
                    entries.add(new LibraryEntry(track.title, track.artist + "  ·  " + track.album,
                            i, false, 1));
                }
            }
        } else {
            LinkedHashMap<String, Integer> grouped = new LinkedHashMap<>();
            for (Track track : tracks) {
                if (!matchesFilter(track) || !matchesQuery(track, query)) continue;
                String name = libraryCategory == CATEGORY_ARTISTS ? track.artist : track.album;
                if (name == null || name.trim().length() == 0) name = "Unknown";
                Integer old = grouped.get(name);
                grouped.put(name, old == null ? 1 : old + 1);
            }
            for (Map.Entry<String, Integer> item : grouped.entrySet()) {
                entries.add(new LibraryEntry(item.getKey(), item.getValue() + " tracks",
                        -1, true, item.getValue()));
            }
        }
        libraryAdapter.setEntries(entries);
    }

    private boolean matchesFilter(Track track) {
        if (quickFilter == FILTER_FAVOURITES) return favouriteIds.contains(track.id);
        if (quickFilter == FILTER_RECENT) return recentIds.contains(track.id);
        return true;
    }

    private boolean matchesQuery(Track track, String query) {
        if (query.length() == 0) return true;
        return track.title.toLowerCase(Locale.getDefault()).contains(query)
                || track.artist.toLowerCase(Locale.getDefault()).contains(query)
                || track.album.toLowerCase(Locale.getDefault()).contains(query);
    }

    private View createPlayerPage() {
        LinearLayout page = pageColumn();
        TextView heading = text("NOW PLAYING", 11, ACCENT, true);
        heading.setLetterSpacing(0.14f);
        page.addView(heading, new LinearLayout.LayoutParams(-1, dp(22)));

        FrameLayout cover = new FrameLayout(this);
        cover.setBackground(roundGradient(dp(20)));
        cover.setClipToOutline(true);
        LinearLayout.LayoutParams coverParams = new LinearLayout.LayoutParams(dp(166), dp(166));
        coverParams.gravity = Gravity.CENTER_HORIZONTAL;
        coverParams.topMargin = dp(5);
        coverParams.bottomMargin = dp(9);
        page.addView(cover, coverParams);

        artworkView = new ImageView(this);
        artworkView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.addView(artworkView, new FrameLayout.LayoutParams(-1, -1));
        artworkFallback = text("♫", 58, ACCENT, true);
        artworkFallback.setGravity(Gravity.CENTER);
        cover.addView(artworkFallback, new FrameLayout.LayoutParams(-1, -1));
        updateArtworkView();

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        page.addView(titleRow, new LinearLayout.LayoutParams(-1, dp(30)));
        LinearLayout titleColumn = new LinearLayout(this);
        titleColumn.setOrientation(LinearLayout.VERTICAL);
        titleRow.addView(titleColumn, new LinearLayout.LayoutParams(0, -1, 1));
        playerTitle = text(currentTrack() == null ? "Choose a song" : currentTrack().title, 15, TEXT, true);
        playerTitle.setSingleLine(true);
        playerTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleColumn.addView(playerTitle);
        playerArtist = text(currentTrack() == null ? "Your library is ready" : currentTrack().artist, 10, MUTED, false);
        playerArtist.setSingleLine(true);
        playerArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleColumn.addView(playerArtist);

        favouriteButton = text(isCurrentFavourite() ? "★" : "☆", 24, ACCENT, true);
        favouriteButton.setGravity(Gravity.CENTER);
        titleRow.addView(favouriteButton, new LinearLayout.LayoutParams(dp(40), -1));
        favouriteButton.setOnClickListener(v -> toggleFavourite());

        playerSeekBar = new SeekBar(this);
        playerSeekBar.setMax(1000);
        playerSeekBar.setProgress(0);
        tintSeekBar(playerSeekBar);
        LinearLayout.LayoutParams seekParams = new LinearLayout.LayoutParams(-1, dp(30));
        seekParams.topMargin = dp(8);
        page.addView(playerSeekBar, seekParams);
        playerSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && elapsedView != null) elapsedView.setText(formatTime(progress));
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
        times.setGravity(Gravity.CENTER_VERTICAL);
        elapsedView = text("0:00", 9, MUTED, false);
        durationView = text(currentTrack() == null ? "0:00" : formatTime((int) currentTrack().duration), 9, MUTED, false);
        times.addView(elapsedView, new LinearLayout.LayoutParams(0, dp(16), 1));
        durationView.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        times.addView(durationView, new LinearLayout.LayoutParams(0, dp(16), 1));
        page.addView(times);

        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams controlsParams = new LinearLayout.LayoutParams(-1, dp(52));
        controlsParams.topMargin = dp(4);
        page.addView(controls, controlsParams);
        TextView previous = control("Ⅱ◀", 14, PANEL_TOP, TEXT);
        TextView play = control(player != null && isPlaying() ? "Ⅱ" : "▶", 19, ACCENT, BG);
        TextView next = control("▶▶", 14, PANEL_TOP, TEXT);
        controls.addView(previous, new LinearLayout.LayoutParams(dp(52), dp(42)));
        LinearLayout.LayoutParams playParams = new LinearLayout.LayoutParams(dp(64), dp(48));
        playParams.setMargins(dp(14), 0, dp(14), 0);
        controls.addView(play, playParams);
        controls.addView(next, new LinearLayout.LayoutParams(dp(52), dp(42)));
        previous.setOnClickListener(v -> playPrevious());
        play.setOnClickListener(v -> {
            togglePlayback();
            showPage(PAGE_PLAYER);
        });
        next.setOnClickListener(v -> playNext());

        TextView tip = text("Tap LIBRARY to choose another track", 9, MUTED, false);
        tip.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tipParams = new LinearLayout.LayoutParams(-1, dp(22));
        tipParams.topMargin = dp(3);
        page.addView(tip, tipParams);

        playPauseButton = play;
        updatePlayerProgressViews();
        return page;
    }

    private View createEqualizerPage() {
        LinearLayout page = pageColumn();
        TextView heading = text("EQUALIZER", 17, TEXT, true);
        heading.setLetterSpacing(0.08f);
        page.addView(heading, new LinearLayout.LayoutParams(-1, dp(27)));
        TextView subtitle = text("Shape your sound with the phone's built-in audio effect", 9, MUTED, false);
        page.addView(subtitle, new LinearLayout.LayoutParams(-1, dp(21)));

        LinearLayout toggleRow = new LinearLayout(this);
        toggleRow.setGravity(Gravity.CENTER_VERTICAL);
        toggleRow.setPadding(dp(12), 0, dp(12), 0);
        toggleRow.setBackground(roundGradient(dp(13)));
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(-1, dp(42));
        toggleParams.topMargin = dp(7);
        page.addView(toggleRow, toggleParams);
        TextView toggleLabel = text("EQUALIZER POWER", 10, TEXT, true);
        toggleRow.addView(toggleLabel, new LinearLayout.LayoutParams(0, -1, 1));
        equalizerToggle = text(equalizerEnabled ? "ON  ●" : "OFF  ○", 10,
                equalizerEnabled ? ACCENT : MUTED, true);
        equalizerToggle.setGravity(Gravity.CENTER);
        toggleRow.addView(equalizerToggle, new LinearLayout.LayoutParams(dp(66), -1));
        toggleRow.setOnClickListener(v -> {
            equalizerEnabled = !equalizerEnabled;
            if (equalizer != null) {
                try { equalizer.setEnabled(equalizerEnabled); } catch (Exception ignored) { }
            }
            equalizerToggle.setText(equalizerEnabled ? "ON  ●" : "OFF  ○");
            equalizerToggle.setTextColor(equalizerEnabled ? ACCENT : MUTED);
        });

        TextView presetLabel = text("RECOMMENDED PRESETS", 9, MUTED, true);
        presetLabel.setLetterSpacing(0.1f);
        LinearLayout.LayoutParams presetLabelParams = new LinearLayout.LayoutParams(-1, dp(25));
        presetLabelParams.topMargin = dp(8);
        page.addView(presetLabel, presetLabelParams);

        HorizontalScrollView presetScroll = new HorizontalScrollView(this);
        presetScroll.setHorizontalScrollBarEnabled(false);
        page.addView(presetScroll, new LinearLayout.LayoutParams(-1, dp(37)));
        presetContainer = new LinearLayout(this);
        presetContainer.setOrientation(LinearLayout.HORIZONTAL);
        presetScroll.addView(presetContainer);
        populatePresets();

        TextView manualLabel = text("MANUAL ADJUSTMENTS", 9, MUTED, true);
        manualLabel.setLetterSpacing(0.1f);
        LinearLayout.LayoutParams manualParams = new LinearLayout.LayoutParams(-1, dp(24));
        manualParams.topMargin = dp(6);
        page.addView(manualLabel, manualParams);

        FrameLayout bandsFrame = new FrameLayout(this);
        LinearLayout.LayoutParams bandsFrameParams = new LinearLayout.LayoutParams(-1, 0, 1);
        page.addView(bandsFrame, bandsFrameParams);
        equalizerBands = new LinearLayout(this);
        equalizerBands.setGravity(Gravity.CENTER);
        equalizerBands.setOrientation(LinearLayout.HORIZONTAL);
        bandsFrame.addView(equalizerBands, new FrameLayout.LayoutParams(-1, -1));

        equalizerStatus = text(player == null ? "Play a track to activate the equalizer." : "Adjust each frequency band.", 9, MUTED, false);
        equalizerStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, dp(25));
        page.addView(equalizerStatus, statusParams);
        buildEqualizerBands();
        return page;
    }

    private void populatePresets() {
        if (presetContainer == null) return;
        presetContainer.removeAllViews();
        if (equalizer == null) {
            addPresetChip("FLAT", -1);
            addPresetChip("BASS", -2);
            addPresetChip("VOCAL", -3);
            return;
        }
        try {
            short count = equalizer.getNumberOfPresets();
            for (short i = 0; i < count; i++) {
                String name = equalizer.getPresetName(i);
                addPresetChip(name == null ? "PRESET " + (i + 1) : name.toUpperCase(Locale.getDefault()), i);
            }
        } catch (Exception ignored) {
            addPresetChip("FLAT", -1);
        }
    }

    private void addPresetChip(String label, int preset) {
        TextView chip = text(label, 8, selectedPreset == preset ? ACCENT : TEXT, true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(10), 0, dp(10), 0);
        chip.setBackground(round(selectedPreset == preset ? PANEL_TOP : PANEL_DARK,
                dp(9), selectedPreset == preset ? ACCENT : LINE));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(31));
        params.setMargins(0, 0, dp(6), 0);
        presetContainer.addView(chip, params);
        chip.setOnClickListener(v -> applyPreset(preset));
    }

    private void applyPreset(int preset) {
        if (equalizer == null) {
            Toast.makeText(this, "Play a song before changing sound presets.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (preset >= 0) {
                equalizer.usePreset((short) preset);
            } else {
                for (short band = 0; band < equalizerBandCount; band++) {
                    short level = 0;
                    if (preset == -2 && band < 2) level = (short) Math.min(equalizerMax, 500);
                    if (preset == -3 && band >= 1 && band <= 3) level = (short) Math.min(equalizerMax, 250);
                    equalizer.setBandLevel(band, level);
                }
            }
            selectedPreset = preset;
            updateEqualizerControls();
        } catch (Exception e) {
            Toast.makeText(this, "This audio effect does not support that preset.", Toast.LENGTH_SHORT).show();
        }
    }

    private void buildEqualizerBands() {
        if (equalizerBands == null) return;
        equalizerBands.removeAllViews();
        if (equalizer == null || equalizerBandCount == 0) {
            TextView unavailable = text("EQUALIZER AVAILABLE WHEN MUSIC IS PLAYING", 9, MUTED, true);
            unavailable.setGravity(Gravity.CENTER);
            equalizerBands.addView(unavailable, new LinearLayout.LayoutParams(-1, -1));
            return;
        }
        int bandCount = Math.min(5, equalizerBandCount);
        for (int i = 0; i < bandCount; i++) {
            final short band = (short) i;
            LinearLayout column = new LinearLayout(this);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER);
            equalizerBands.addView(column, new LinearLayout.LayoutParams(0, -1, 1));

            VerticalSeekBar slider = new VerticalSeekBar(this);
            slider.setMax(100);
            tintSeekBar(slider);
            LinearLayout.LayoutParams sliderParams = new LinearLayout.LayoutParams(dp(34), dp(132));
            sliderParams.gravity = Gravity.CENTER;
            column.addView(slider, sliderParams);
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                    if (!fromUser || equalizer == null) return;
                    short level = (short) (equalizerMin
                            + ((equalizerMax - equalizerMin) * progress / 100));
                    try {
                        equalizer.setBandLevel(band, level);
                        selectedPreset = -99;
                        updatePresetSelection();
                    } catch (Exception ignored) { }
                }
                @Override public void onStartTrackingTouch(SeekBar bar) { }
                @Override public void onStopTrackingTouch(SeekBar bar) { }
            });

            TextView frequency = text(getBandLabel(band), 8, MUTED, true);
            frequency.setGravity(Gravity.CENTER);
            column.addView(frequency, new LinearLayout.LayoutParams(-1, dp(22)));
            try {
                short level = equalizer.getBandLevel(band);
                slider.setProgress(levelToProgress(level));
            } catch (Exception ignored) {
                slider.setProgress(50);
            }
        }
    }

    private String getBandLabel(short band) {
        if (equalizer == null) return "";
        try {
            int hz = equalizer.getCenterFreq(band) / 1000;
            if (hz >= 1000) return String.format(Locale.getDefault(), "%.1fk", hz / 1000.0);
            return hz + "Hz";
        } catch (Exception e) {
            return "Band " + (band + 1);
        }
    }

    private int levelToProgress(short level) {
        if (equalizerMax == equalizerMin) return 50;
        return Math.max(0, Math.min(100,
                (int) ((level - equalizerMin) * 100.0 / (equalizerMax - equalizerMin))));
    }

    private void updateEqualizerControls() {
        if (equalizerBands != null) buildEqualizerBands();
        updatePresetSelection();
        if (equalizerStatus != null) {
            equalizerStatus.setText(equalizer == null
                    ? "Play a track to activate the equalizer."
                    : "Changes apply to the currently playing track.");
        }
    }

    private void updatePresetSelection() {
        if (presetContainer == null) return;
        for (int i = 0; i < presetContainer.getChildCount(); i++) {
            View child = presetContainer.getChildAt(i);
            if (child instanceof TextView) {
                TextView chip = (TextView) child;
                boolean selected = (i == selectedPreset);
                chip.setTextColor(selected ? ACCENT : TEXT);
                chip.setBackground(round(selected ? PANEL_TOP : PANEL_DARK,
                        dp(9), selected ? ACCENT : LINE));
            }
        }
    }

    private void attachEqualizer() {
        releaseEqualizer();
        if (player == null) return;
        try {
            equalizer = new Equalizer(0, player.getAudioSessionId());
            equalizer.setEnabled(equalizerEnabled);
            short[] range = equalizer.getBandLevelRange();
            equalizerMin = range[0];
            equalizerMax = range[1];
            equalizerBandCount = equalizer.getNumberOfBands();
            selectedPreset = -1;
        } catch (Exception e) {
            releaseEqualizer();
            equalizerBandCount = 0;
        }
        if (activePage == PAGE_EQUALIZER) showPage(PAGE_EQUALIZER);
    }

    private void releaseEqualizer() {
        if (equalizer != null) {
            try { equalizer.setEnabled(false); } catch (Exception ignored) { }
            try { equalizer.release(); } catch (Exception ignored) { }
            equalizer = null;
        }
        equalizerBandCount = 0;
    }

    private void checkStoragePermission() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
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
                Toast.makeText(this, "Storage access is needed to read your music.", Toast.LENGTH_LONG).show();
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
                MediaStore.Audio.Media.ALBUM,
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
                int albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM);
                int durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION);
                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idColumn);
                    Uri songUri = ContentUris.withAppendedId(collection, id);
                    tracks.add(new Track(id, songUri,
                            safe(cursor.getString(titleColumn), "Unknown track"),
                            safe(cursor.getString(artistColumn), "Unknown artist"),
                            safe(cursor.getString(albumColumn), "Unknown album"),
                            cursor.getLong(durationColumn)));
                }
            }
        } catch (SecurityException e) {
            Toast.makeText(this, "Storage permission was not granted.", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't scan music on this device.", Toast.LENGTH_SHORT).show();
        } finally {
            if (cursor != null) cursor.close();
        }
        refreshLibraryEntries();
    }

    private String safe(String value, String fallback) {
        if (value == null || value.trim().length() == 0 || "<unknown>".equalsIgnoreCase(value)) return fallback;
        return value.trim();
    }

    private void playTrack(int index) {
        if (index < 0 || index >= tracks.size()) return;
        releaseEqualizer();
        releasePlayer();
        currentIndex = index;
        Track track = tracks.get(index);
        addRecent(track.id);
        try {
            player = MediaPlayer.create(this, track.uri);
            if (player == null) {
                Toast.makeText(this, "This audio file couldn't be opened.", Toast.LENGTH_SHORT).show();
                return;
            }
            player.setOnCompletionListener(mp -> playNext());
            player.start();
            loadCurrentArtwork();
            attachEqualizer();
            updateMediaSession();
            refreshLibraryEntries();
            if (activePage == PAGE_PLAYER) showPage(PAGE_PLAYER);
        } catch (Exception e) {
            releaseEqualizer();
            releasePlayer();
            Toast.makeText(this, "Playback failed for this track.", Toast.LENGTH_SHORT).show();
        }
    }

    private void togglePlayback() {
        if (player == null) {
            if (currentIndex >= 0) playTrack(currentIndex);
            else if (!tracks.isEmpty()) playTrack(0);
            else Toast.makeText(this, "Add MP3 files to the Music folder first.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (player.isPlaying()) player.pause();
            else player.start();
            if (playPauseButton != null) playPauseButton.setText(player.isPlaying() ? "Ⅱ" : "▶");
        } catch (IllegalStateException e) {
            Toast.makeText(this, "Playback is not ready yet.", Toast.LENGTH_SHORT).show();
        }
        updateMediaSession();
        if (playPauseButton != null) playPauseButton.setText(isPlaying() ? "Ⅱ" : "▶");
    }

    private boolean isPlaying() {
        try { return player != null && player.isPlaying(); }
        catch (IllegalStateException e) { return false; }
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
        int previous = currentIndex <= 0 ? tracks.size() - 1 : currentIndex - 1;
        playTrack(previous);
    }

    private void toggleFavourite() {
        Track track = currentTrack();
        if (track == null) return;
        if (favouriteIds.contains(track.id)) favouriteIds.remove(track.id);
        else favouriteIds.add(track.id);
        saveSavedLists();
        if (favouriteButton != null) {
            favouriteButton.setText(favouriteIds.contains(track.id) ? "★" : "☆");
        }
        refreshLibraryEntries();
    }

    private boolean isCurrentFavourite() {
        Track track = currentTrack();
        return track != null && favouriteIds.contains(track.id);
    }

    private Track currentTrack() {
        return currentIndex >= 0 && currentIndex < tracks.size() ? tracks.get(currentIndex) : null;
    }

    private void addRecent(long id) {
        recentIds.remove(id);
        recentIds.add(0, id);
        while (recentIds.size() > 30) recentIds.remove(recentIds.size() - 1);
        saveSavedLists();
    }

    private void loadSavedLists() {
        Set<String> savedFavourites = preferences.getStringSet("favourites", new HashSet<String>());
        for (String id : savedFavourites) {
            try { favouriteIds.add(Long.parseLong(id)); } catch (NumberFormatException ignored) { }
        }
        String savedRecent = preferences.getString("recent", "");
        if (savedRecent.length() > 0) {
            String[] ids = savedRecent.split(",");
            for (String id : ids) {
                try { recentIds.add(Long.parseLong(id)); } catch (NumberFormatException ignored) { }
            }
        }
    }

    private void saveSavedLists() {
        Set<String> savedFavourites = new HashSet<>();
        for (Long id : favouriteIds) savedFavourites.add(String.valueOf(id));
        StringBuilder recent = new StringBuilder();
        for (Long id : recentIds) {
            if (recent.length() > 0) recent.append(",");
            recent.append(id);
        }
        preferences.edit().putStringSet("favourites", savedFavourites)
                .putString("recent", recent.toString()).apply();
    }

    private void updateArtworkView() {
        if (artworkView == null || artworkFallback == null) return;
        if (currentArtwork != null && !currentArtwork.isRecycled()) {
            artworkView.setImageBitmap(currentArtwork);
            artworkFallback.setVisibility(View.GONE);
        } else {
            artworkView.setImageDrawable(null);
            artworkFallback.setVisibility(View.VISIBLE);
        }
    }

    private void loadCurrentArtwork() {
        if (currentArtwork != null && !currentArtwork.isRecycled()) {
            currentArtwork.recycle();
            currentArtwork = null;
        }
        Track track = currentTrack();
        if (track == null) {
            updateArtworkView();
            return;
        }
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(this, track.uri);
            byte[] picture = retriever.getEmbeddedPicture();
            if (picture != null && picture.length > 0) {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(picture, 0, picture.length, bounds);
                int sample = 1;
                while (bounds.outWidth / sample > 320 || bounds.outHeight / sample > 320) sample *= 2;
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = sample;
                options.inPreferredConfig = Bitmap.Config.RGB_565;
                currentArtwork = BitmapFactory.decodeByteArray(picture, 0, picture.length, options);
            }
        } catch (Exception ignored) {
            currentArtwork = null;
        } finally {
            try { retriever.release(); } catch (Exception ignored) { }
        }
        updateArtworkView();
    }

    private void updatePlayerProgressViews() {
        Track track = currentTrack();
        if (track == null) return;
        if (playerTitle != null) playerTitle.setText(track.title);
        if (playerArtist != null) playerArtist.setText(track.artist + "  ·  " + track.album);
        if (favouriteButton != null) favouriteButton.setText(isCurrentFavourite() ? "★" : "☆");
        if (playPauseButton != null) playPauseButton.setText(isPlaying() ? "Ⅱ" : "▶");
        if (durationView != null) durationView.setText(formatTime((int) track.duration));
        if (playerSeekBar != null && player != null) {
            try {
                playerSeekBar.setMax(player.getDuration());
                playerSeekBar.setProgress(player.getCurrentPosition());
            } catch (IllegalStateException ignored) { }
        }
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.setOnCompletionListener(null); } catch (Exception ignored) { }
            try { player.reset(); } catch (Exception ignored) { }
            try { player.release(); } catch (Exception ignored) { }
            player = null;
        }
    }

    private LinearLayout pageColumn() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(5), dp(4), dp(5), dp(3));
        page.setBackgroundColor(Color.TRANSPARENT);
        return page;
    }

    private TextView control(String label, int size, int background, int foreground) {
        TextView button = text(label, size, foreground, true);
        button.setGravity(Gravity.CENTER);
        button.setBackground(round(background, dp(15), LINE));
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

    private GradientDrawable round(int color, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        if (stroke != Color.TRANSPARENT) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private GradientDrawable roundGradient(int radius) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{PANEL_TOP, PANEL_BOTTOM, PANEL_DARK});
        drawable.setCornerRadius(radius);
        drawable.setStroke(dp(1), LINE);
        return drawable;
    }

    private void tintSeekBar(SeekBar bar) {
        bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        bar.setThumbTintList(ColorStateList.valueOf(ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(LINE));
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
        releaseEqualizer();
        releasePlayer();
        if (mediaSession != null) {
            try { mediaSession.setActive(false); } catch (Exception ignored) { }
            try { mediaSession.release(); } catch (Exception ignored) { }
            mediaSession = null;
        }
        if (notificationManager != null) notificationManager.cancel(MEDIA_NOTIFICATION_ID);
        if (currentArtwork != null && !currentArtwork.isRecycled()) {
            currentArtwork.recycle();
            currentArtwork = null;
        }
        super.onDestroy();
    }

    private class LibraryAdapter extends BaseAdapter {
        private final ArrayList<LibraryEntry> entries = new ArrayList<>();

        void setEntries(ArrayList<LibraryEntry> values) {
            entries.clear();
            entries.addAll(values);
            notifyDataSetChanged();
        }

        @Override public int getCount() { return entries.size(); }
        @Override public LibraryEntry getItem(int position) { return entries.get(position); }
        @Override public long getItemId(int position) {
            LibraryEntry entry = entries.get(position);
            return entry.group ? position : entry.trackIndex;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView symbol;
            LinearLayout labels;
            TextView title;
            TextView subtitle;
            TextView trailing;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
                symbol = (TextView) row.getChildAt(0);
                labels = (LinearLayout) row.getChildAt(1);
                title = (TextView) labels.getChildAt(0);
                subtitle = (TextView) labels.getChildAt(1);
                trailing = (TextView) row.getChildAt(2);
            } else {
                row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(5), dp(5), dp(5), dp(5));
                symbol = text("♫", 17, ACCENT, true);
                symbol.setGravity(Gravity.CENTER);
                symbol.setBackground(round(PANEL_TOP, dp(11), LINE));
                row.addView(symbol, new LinearLayout.LayoutParams(dp(38), dp(38)));
                labels = new LinearLayout(MainActivity.this);
                labels.setOrientation(LinearLayout.VERTICAL);
                labels.setPadding(dp(9), 0, dp(4), 0);
                row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
                title = text("", 11, TEXT, true);
                title.setSingleLine(true);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                subtitle = text("", 9, MUTED, false);
                subtitle.setSingleLine(true);
                subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
                labels.addView(title, new LinearLayout.LayoutParams(-1, dp(19)));
                labels.addView(subtitle, new LinearLayout.LayoutParams(-1, dp(16)));
                trailing = text("›", 18, MUTED, true);
                trailing.setGravity(Gravity.CENTER);
                row.addView(trailing, new LinearLayout.LayoutParams(dp(22), dp(38)));
            }
            LibraryEntry entry = getItem(position);
            symbol.setText(entry.group ? "♪" : "♫");
            title.setText(entry.title);
            subtitle.setText(entry.subtitle);
            trailing.setText(entry.group ? String.valueOf(entry.count) : "›");
            if (!entry.group && currentIndex == entry.trackIndex) {
                title.setTextColor(ACCENT);
                symbol.setTextColor(ACCENT);
            } else {
                title.setTextColor(TEXT);
                symbol.setTextColor(PURPLE);
            }
            return row;
        }
    }

    private static class Track {
        final long id;
        final Uri uri;
        final String title;
        final String artist;
        final String album;
        final long duration;

        Track(long id, Uri uri, String title, String artist, String album, long duration) {
            this.id = id;
            this.uri = uri;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.duration = duration;
        }
    }

    private static class LibraryEntry {
        final String title;
        final String subtitle;
        final int trackIndex;
        final boolean group;
        final int count;

        LibraryEntry(String title, String subtitle, int trackIndex, boolean group, int count) {
            this.title = title;
            this.subtitle = subtitle;
            this.trackIndex = trackIndex;
            this.group = group;
            this.count = count;
        }
    }

    /** SeekBar rotated for the compact vertical equalizer sliders in the reference UI. */
    private static class VerticalSeekBar extends SeekBar {
        public VerticalSeekBar(Activity context) {
            super(context);
        }

        @Override
        protected synchronized void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(heightMeasureSpec, widthMeasureSpec);
            setMeasuredDimension(getMeasuredHeight(), getMeasuredWidth());
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.rotate(-90);
            canvas.translate(-getHeight(), 0);
            super.onDraw(canvas);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (!isEnabled()) return false;
            if (event.getAction() == MotionEvent.ACTION_DOWN
                    || event.getAction() == MotionEvent.ACTION_MOVE
                    || event.getAction() == MotionEvent.ACTION_UP) {
                int progress = getMax() - (int) (getMax() * event.getY() / Math.max(1, getHeight()));
                setProgress(Math.max(0, Math.min(getMax(), progress)));
                if (event.getAction() == MotionEvent.ACTION_UP) performClick();
                return true;
            }
            return true;
        }

        @Override
        public boolean performClick() {
            super.performClick();
            return true;
        }
    }
}
