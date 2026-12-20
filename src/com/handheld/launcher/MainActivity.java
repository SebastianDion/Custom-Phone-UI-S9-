package com.handheld.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final String PREFS_NAME = "gamedeck_prefs";
    private static final String KEY_PINNED = "pinned_pkgs_v1";
    private static final String KEY_DARK = "dark_mode_v1";
    private static final String KEY_NOTES = "notes_md_v1";
    private static final String KEY_BOOT_COUNT = "last_boot_count_v2";
    private static final String KEY_WALLPAPER = "wallpaper_set_v1";
    private static final String DEFAULT_PINNED =
        "com.pokedaisy.app,com.fastemulator.gba,com.sky.SkyEmu,me.magnum.melonds," +
        "org.pkforge.app,com.playstack.balatro.android,com.roblox.client,com.rtsoft.growtopia,com.nextgen.nh";

    private boolean isDark;
    private String cBg, cCard, cCardHi, cDock, cStroke, cStrokeActive, cText, cMuted, cAccent, cPillText, cGreen, cDanger;
    private Typeface pixelFont;
    private Typeface pixelBold;

    private TextView dockClockText;
    private TextView dockDateText;
    private TextView memText;
    private TextView battText;
    private GridLayout channelGrid;
    private LinearLayout gbaListContainer;
    private TextView gbaCountText;
    private LinearLayout notesListContainer;
    private ScrollView mainScroll;
    private FrameLayout allAppsDrawer;
    private GridLayout allAppsGrid;
    private TextView tabAll, tabGames, tabApps;
    private TextView toastBanner;
    private TextView dropRemoveZone;
    private FrameLayout bootOverlay;
    private TextView bootSubtitle;
    private String currentLibFilter = "all";

    private SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int batteryLevel = -1;
    private float batteryTemp = 0f;

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int temp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            if (level >= 0 && scale > 0) {
                batteryLevel = (level * 100) / scale;
            }
            batteryTemp = temp / 10f;
            updateSystemStats();
        }
    };

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            updateClock();
            updateSystemStats();
            handler.postDelayed(this, 10000);
        }
    };

    private final Runnable hideToastRunnable = new Runnable() {
        @Override
        public void run() {
            if (toastBanner != null) {
                toastBanner.animate().alpha(0f).setDuration(220).withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        toastBanner.setVisibility(View.GONE);
                    }
                }).start();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int nightMask = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        isDark = prefs.getBoolean(KEY_DARK, nightMask == Configuration.UI_MODE_NIGHT_YES);
        applyPalette();

        Window w = getWindow();
        w.setStatusBarColor(Color.parseColor(cBg));
        w.setNavigationBarColor(Color.parseColor(cDock));
        if (!isDark) {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        } else {
            w.getDecorView().setSystemUiVisibility(0);
        }

        try {
            pixelFont = Typeface.createFromAsset(getAssets(), "fonts/PixelOperator.ttf");
            pixelBold = Typeface.createFromAsset(getAssets(), "fonts/PixelOperator-Bold.ttf");
        } catch (Exception e) {
            pixelFont = Typeface.MONOSPACE;
            pixelBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
        }

        try {
            ContentResolver.setMasterSyncAutomatically(false);
        } catch (Exception ignored) {}

        buildUi();
        maybeShowBootSplash();
        applySystemWallpaperOnce();
        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    private void applySystemWallpaperOnce() {
        if (prefs.getBoolean(KEY_WALLPAPER, false)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    WallpaperManager.getInstance(MainActivity.this).setResource(R.drawable.library_bg);
                    prefs.edit().putBoolean(KEY_WALLPAPER, true).apply();
                } catch (Exception ignored) {}
            }
        }).start();
    }

    private void maybeShowBootSplash() {
        int currentBoot = -2;
        try {
            currentBoot = Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (Exception ignored) {}
        int lastBoot = prefs.getInt(KEY_BOOT_COUNT, -99);
        if (currentBoot == lastBoot) return;

        prefs.edit().putInt(KEY_BOOT_COUNT, currentBoot).apply();
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        bootOverlay.setAlpha(1f);
        bootOverlay.setVisibility(View.VISIBLE);

        final int[] step = {0};
        final Runnable dotAnim = new Runnable() {
            @Override
            public void run() {
                if (bootOverlay.getVisibility() != View.VISIBLE) return;
                step[0] = (step[0] % 3) + 1;
                String dots = step[0] == 1 ? "." : (step[0] == 2 ? ".." : "...");
                bootSubtitle.setText("Roundtable booting" + dots);
                handler.postDelayed(this, 420);
            }
        };
        handler.post(dotAnim);

        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                handler.removeCallbacks(dotAnim);
                bootOverlay.animate().alpha(0f).setDuration(350).withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        bootOverlay.setVisibility(View.GONE);
                        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                    }
                }).start();
            }
        }, 3200);
    }

    private void applyPalette() {
        if (isDark) {
            cBg = "#14110E";
            cCard = "#251E18";
            cCardHi = "#332920";
            cDock = "#1D1813";
            cStroke = "#443628";
            cStrokeActive = "#E5B54F";
            cText = "#F6EFE2";
            cMuted = "#A89985";
            cAccent = "#E5B54F";
            cPillText = "#1B150E";
            cGreen = "#86C174";
            cDanger = "#E06C65";
        } else {
            cBg = "#F3ECE0";
            cCard = "#FFFDF8";
            cCardHi = "#FFF5DB";
            cDock = "#E9DFCD";
            cStroke = "#D5C8B2";
            cStrokeActive = "#D49B27";
            cText = "#231B13";
            cMuted = "#7A6B5A";
            cAccent = "#F0BE52";
            cPillText = "#231B13";
            cGreen = "#3D7A47";
            cDanger = "#C94A4A";
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateClock();
        updateSystemStats();
        refreshChannelGrid();
        refreshGbaStats();
        refreshNotes();
        handler.removeCallbacks(tickRunnable);
        handler.post(tickRunnable);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tickRunnable);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(batteryReceiver); } catch (Exception ignored) {}
    }

    @Override
    public void onBackPressed() {
        if (allAppsDrawer.getVisibility() == View.VISIBLE) {
            allAppsDrawer.setVisibility(View.GONE);
            mainScroll.setVisibility(View.VISIBLE);
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable roundedBox(String fillHex, int radiusDp, String strokeHex, int strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(dp(radiusDp));
        if (strokeHex != null && strokeDp > 0) {
            gd.setStroke(dp(strokeDp), Color.parseColor(strokeHex));
        }
        return gd;
    }

    private Drawable channelTileBg(String topHex, String bottomHex, String strokeHex, int strokeDp) {
        GradientDrawable body = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{Color.parseColor(topHex), Color.parseColor(bottomHex)});
        body.setCornerRadius(dp(18));
        body.setStroke(dp(strokeDp), Color.parseColor(strokeHex));
        return body;
    }

    // Custom console-styled floating toast (no system Toast)
    private void showConsoleToast(String message) {
        if (toastBanner == null) return;
        handler.removeCallbacks(hideToastRunnable);
        toastBanner.setText(message);
        toastBanner.setAlpha(1f);
        toastBanner.setVisibility(View.VISIBLE);
        handler.postDelayed(hideToastRunnable, 2200);
    }

    // Custom SweetAlert-style modal dialog (no system AlertDialog)
    private Dialog createSwalDialog(String title, String message, View customContent,
                                  String confirmLabel, String confirmColor, final Runnable onConfirm) {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundedBox(cCard, 22, cStrokeActive, 2));
        box.setPadding(dp(20), dp(20), dp(20), dp(18));
        box.setMinimumWidth(dp(300));

        TextView titleTv = new TextView(this);
        titleTv.setText(title);
        titleTv.setTypeface(pixelBold);
        titleTv.setTextColor(Color.parseColor(cText));
        titleTv.setTextSize(22);
        titleTv.setPadding(0, 0, 0, dp(6));
        box.addView(titleTv);

        if (message != null && !message.isEmpty()) {
            TextView msgTv = new TextView(this);
            msgTv.setText(message);
            msgTv.setTypeface(pixelFont);
            msgTv.setTextColor(Color.parseColor(cMuted));
            msgTv.setTextSize(17);
            msgTv.setPadding(0, 0, 0, dp(14));
            box.addView(msgTv);
        }

        if (customContent != null) {
            LinearLayout.LayoutParams ccLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ccLp.bottomMargin = dp(14);
            customContent.setLayoutParams(ccLp);
            box.addView(customContent);
        }

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);

        TextView cancelBtn = new TextView(this);
        cancelBtn.setText("Cancel");
        cancelBtn.setTypeface(pixelBold);
        cancelBtn.setTextColor(Color.parseColor(cText));
        cancelBtn.setTextSize(16);
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setPadding(dp(16), dp(9), dp(16), dp(9));
        cancelBtn.setBackground(roundedBox(cDock, 99, cStroke, 1));
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        btnRow.addView(cancelBtn);

        if (confirmLabel != null && onConfirm != null) {
            TextView okBtn = new TextView(this);
            okBtn.setText(confirmLabel);
            okBtn.setTypeface(pixelBold);
            okBtn.setTextColor(Color.parseColor(cDanger.equals(confirmColor) ? "#FFFFFF" : cPillText));
            okBtn.setTextSize(16);
            okBtn.setGravity(Gravity.CENTER);
            okBtn.setPadding(dp(18), dp(9), dp(18), dp(9));
            okBtn.setBackground(roundedBox(confirmColor, 99, confirmColor, 1));
            LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            okLp.leftMargin = dp(10);
            okBtn.setLayoutParams(okLp);
            okBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dlg.dismiss();
                    onConfirm.run();
                }
            });
            btnRow.addView(okBtn);
        }

        box.addView(btnRow);
        dlg.setContentView(box);
        return dlg;
    }

    private void buildUi() {
        FrameLayout outer = new FrameLayout(this);
        int[] homeGrad = isDark
            ? new int[]{Color.parseColor("#14110E"), Color.parseColor("#261C12"), Color.parseColor("#0C0907")}
            : new int[]{Color.parseColor("#F3ECE0"), Color.parseColor("#E9D7B7"), Color.parseColor("#D9C096")};
        outer.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, homeGrad));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        mainScroll = new ScrollView(this);
        mainScroll.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        mainScroll.setLayoutParams(scrollLp);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        // Top Screen: Full-bleed Elden Ring art with Memory & Status HUD
        FrameLayout topScreen = new FrameLayout(this);
        topScreen.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(195)));

        ImageView heroImg = new ImageView(this);
        heroImg.setImageResource(R.drawable.elden_hero);
        heroImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        heroImg.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        View bottomFade = new View(this);
        int bgColor = Color.parseColor(cBg);
        int bgTrans = Color.argb(0, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor));
        int bgMid = Color.argb(175, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor));
        bottomFade.setBackground(new GradientDrawable(
            GradientDrawable.Orientation.BOTTOM_TOP, new int[]{bgColor, bgMid, bgTrans}));
        bottomFade.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, dp(95), Gravity.BOTTOM));

        LinearLayout hudRow = new LinearLayout(this);
        hudRow.setOrientation(LinearLayout.HORIZONTAL);
        hudRow.setGravity(Gravity.CENTER_VERTICAL);
        hudRow.setPadding(dp(14), dp(12), dp(14), dp(8));
        hudRow.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        memText = new TextView(this);
        memText.setTypeface(pixelFont);
        memText.setTextColor(Color.WHITE);
        memText.setTextSize(15);
        memText.setPadding(dp(10), dp(5), dp(10), dp(5));
        memText.setBackground(roundedBox("#8818130E", 99, "#55FFFFFF", 1));

        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));

        TextView themePill = new TextView(this);
        themePill.setText(isDark ? "Day" : "Night");
        themePill.setTypeface(pixelBold);
        themePill.setTextColor(Color.WHITE);
        themePill.setTextSize(15);
        themePill.setPadding(dp(12), dp(5), dp(12), dp(5));
        themePill.setBackground(roundedBox("#8818130E", 99, "#55FFFFFF", 1));
        LinearLayout.LayoutParams tpLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tpLp.rightMargin = dp(6);
        themePill.setLayoutParams(tpLp);
        themePill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.edit().putBoolean(KEY_DARK, !isDark).apply();
                recreate();
            }
        });

        battText = new TextView(this);
        battText.setTypeface(pixelFont);
        battText.setTextColor(Color.WHITE);
        battText.setTextSize(15);
        battText.setPadding(dp(10), dp(5), dp(10), dp(5));
        battText.setBackground(roundedBox("#8818130E", 99, "#55FFFFFF", 1));

        hudRow.addView(memText);
        hudRow.addView(spacer);
        hudRow.addView(themePill);
        hudRow.addView(battText);

        TextView heroTitle = new TextView(this);
        heroTitle.setText(isDark ? "Roundtable Channels" : "Limgrave Channels");
        heroTitle.setTypeface(pixelBold);
        heroTitle.setTextColor(Color.parseColor(cText));
        heroTitle.setTextSize(26);
        heroTitle.setPadding(dp(16), 0, dp(16), dp(6));
        heroTitle.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        topScreen.addView(heroImg);
        topScreen.addView(bottomFade);
        topScreen.addView(hudRow);
        topScreen.addView(heroTitle);
        content.addView(topScreen);

        // 3-Column Channel Grid
        channelGrid = new GridLayout(this);
        channelGrid.setColumnCount(3);
        channelGrid.setPadding(dp(12), dp(6), dp(12), dp(10));
        content.addView(channelGrid);

        // Memory Card - GBA Saves
        LinearLayout gbaWrapper = new LinearLayout(this);
        gbaWrapper.setOrientation(LinearLayout.VERTICAL);
        gbaWrapper.setPadding(dp(16), dp(4), dp(16), dp(12));

        LinearLayout gbaCard = new LinearLayout(this);
        gbaCard.setOrientation(LinearLayout.VERTICAL);
        gbaCard.setBackground(roundedBox(cCard, 18, cStroke, 1));
        gbaCard.setElevation(dp(2));
        gbaCard.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout gbaHeader = new LinearLayout(this);
        gbaHeader.setOrientation(LinearLayout.HORIZONTAL);
        gbaHeader.setGravity(Gravity.CENTER_VERTICAL);
        gbaHeader.setPadding(0, 0, 0, dp(4));

        TextView gbaTitle = new TextView(this);
        gbaTitle.setText("Memory Card  -  GBA & NDS");
        gbaTitle.setTypeface(pixelBold);
        gbaTitle.setTextColor(Color.parseColor(cText));
        gbaTitle.setTextSize(18);
        gbaTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        gbaCountText = new TextView(this);
        gbaCountText.setTypeface(pixelFont);
        gbaCountText.setTextColor(Color.parseColor(cMuted));
        gbaCountText.setTextSize(15);

        gbaHeader.addView(gbaTitle);
        gbaHeader.addView(gbaCountText);
        gbaCard.addView(gbaHeader);

        gbaListContainer = new LinearLayout(this);
        gbaListContainer.setOrientation(LinearLayout.VERTICAL);
        gbaCard.addView(gbaListContainer);
        gbaWrapper.addView(gbaCard);
        content.addView(gbaWrapper);

        // Quick Notes & Links Card (syncs to /sdcard/Documents/GameDeckNotes.md for Obsidian)
        LinearLayout notesWrapper = new LinearLayout(this);
        notesWrapper.setOrientation(LinearLayout.VERTICAL);
        notesWrapper.setPadding(dp(16), 0, dp(16), dp(16));

        LinearLayout notesCard = new LinearLayout(this);
        notesCard.setOrientation(LinearLayout.VERTICAL);
        notesCard.setBackground(roundedBox(cCard, 18, cStroke, 1));
        notesCard.setElevation(dp(2));
        notesCard.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout notesHeader = new LinearLayout(this);
        notesHeader.setOrientation(LinearLayout.HORIZONTAL);
        notesHeader.setGravity(Gravity.CENTER_VERTICAL);
        notesHeader.setPadding(0, 0, 0, dp(6));

        TextView notesTitle = new TextView(this);
        notesTitle.setText("Notes & Links");
        notesTitle.setTypeface(pixelBold);
        notesTitle.setTextColor(Color.parseColor(cText));
        notesTitle.setTextSize(18);
        notesTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView addNoteBtn = new TextView(this);
        addNoteBtn.setText("+ Note");
        addNoteBtn.setTypeface(pixelBold);
        addNoteBtn.setTextColor(Color.parseColor(cPillText));
        addNoteBtn.setTextSize(14);
        addNoteBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        addNoteBtn.setBackground(roundedBox(cAccent, 99, cAccent, 1));
        LinearLayout.LayoutParams anLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        anLp.rightMargin = dp(6);
        addNoteBtn.setLayoutParams(anLp);
        addNoteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAddNoteDialog();
            }
        });

        TextView obsBtn = new TextView(this);
        obsBtn.setText("Obsidian");
        obsBtn.setTypeface(pixelBold);
        obsBtn.setTextColor(Color.parseColor(cText));
        obsBtn.setTextSize(14);
        obsBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        obsBtn.setBackground(roundedBox(cDock, 99, cStroke, 1));
        obsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openInObsidian();
            }
        });

        notesHeader.addView(notesTitle);
        notesHeader.addView(addNoteBtn);
        notesHeader.addView(obsBtn);
        notesCard.addView(notesHeader);

        notesListContainer = new LinearLayout(this);
        notesListContainer.setOrientation(LinearLayout.VERTICAL);
        notesCard.addView(notesListContainer);
        notesWrapper.addView(notesCard);
        content.addView(notesWrapper);

        // Gaming Mode Card (Display Resolution Switcher: HD+ 720x1480 <-> FHD+ 1080x2220)
        LinearLayout gmWrapper = new LinearLayout(this);
        gmWrapper.setOrientation(LinearLayout.VERTICAL);
        gmWrapper.setPadding(dp(16), 0, dp(16), dp(16));

        LinearLayout gmCard = new LinearLayout(this);
        gmCard.setOrientation(LinearLayout.HORIZONTAL);
        gmCard.setGravity(Gravity.CENTER_VERTICAL);
        gmCard.setBackground(roundedBox(cCard, 18, cStroke, 1));
        gmCard.setElevation(dp(2));
        gmCard.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout gmLeft = new LinearLayout(this);
        gmLeft.setOrientation(LinearLayout.VERTICAL);
        gmLeft.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView gmTitle = new TextView(this);
        gmTitle.setText("Gaming Mode");
        gmTitle.setTypeface(pixelBold);
        gmTitle.setTextColor(Color.parseColor(cText));
        gmTitle.setTextSize(17);

        boolean isHdNow = isCurrentDisplayHd();
        TextView gmSub = new TextView(this);
        gmSub.setText(isHdNow ? "HD+ 720x1480 · Sync Off" : "FHD+ 1080x2220 · Sync Off");
        gmSub.setTypeface(pixelFont);
        gmSub.setTextColor(Color.parseColor(isHdNow ? cGreen : cMuted));
        gmSub.setTextSize(13);

        gmLeft.addView(gmTitle);
        gmLeft.addView(gmSub);

        TextView btnHd = new TextView(this);
        btnHd.setText("HD+");
        btnHd.setTypeface(pixelBold);
        btnHd.setTextColor(Color.parseColor(isHdNow ? cPillText : cText));
        btnHd.setTextSize(14);
        btnHd.setPadding(dp(12), dp(6), dp(12), dp(6));
        btnHd.setBackground(roundedBox(isHdNow ? cAccent : cDock, 99, isHdNow ? cAccent : cStroke, 1));
        LinearLayout.LayoutParams hdLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hdLp.rightMargin = dp(6);
        btnHd.setLayoutParams(hdLp);
        btnHd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setDisplayMode(720, 1480, 280, "Gaming Mode: HD+ (720x1480)");
            }
        });

        TextView btnFhd = new TextView(this);
        btnFhd.setText("1080x2220");
        btnFhd.setTypeface(pixelBold);
        btnFhd.setTextColor(Color.parseColor(!isHdNow ? cPillText : cText));
        btnFhd.setTextSize(14);
        btnFhd.setPadding(dp(12), dp(6), dp(12), dp(6));
        btnFhd.setBackground(roundedBox(!isHdNow ? cAccent : cDock, 99, !isHdNow ? cAccent : cStroke, 1));
        btnFhd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setDisplayMode(1080, 2220, 420, "Display: FHD+ (1080x2220)");
            }
        });

        gmCard.addView(gmLeft);
        gmCard.addView(btnHd);
        gmCard.addView(btnFhd);
        gmWrapper.addView(gmCard);
        content.addView(gmWrapper);

        mainScroll.addView(content);
        root.addView(mainScroll);

        // PS4-style Library Drawer
        allAppsDrawer = new FrameLayout(this);
        allAppsDrawer.setVisibility(View.GONE);
        allAppsDrawer.setLayoutParams(scrollLp);

        ImageView libBg = new ImageView(this);
        libBg.setImageResource(R.drawable.library_bg);
        libBg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        libBg.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        View libScrim = new View(this);
        libScrim.setBackgroundColor(Color.parseColor("#B0100D0C"));
        libScrim.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout libContent = new LinearLayout(this);
        libContent.setOrientation(LinearLayout.VERTICAL);
        libContent.setPadding(dp(14), dp(16), dp(14), dp(8));

        LinearLayout libHeader = new LinearLayout(this);
        libHeader.setOrientation(LinearLayout.HORIZONTAL);
        libHeader.setGravity(Gravity.CENTER_VERTICAL);
        libHeader.setPadding(dp(2), 0, dp(2), dp(12));

        TextView drawerTitle = new TextView(this);
        drawerTitle.setText("Library");
        drawerTitle.setTypeface(pixelBold);
        drawerTitle.setTextColor(Color.WHITE);
        drawerTitle.setTextSize(28);
        drawerTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView sortBadge = new TextView(this);
        sortBadge.setText("Name: A-Z");
        sortBadge.setTypeface(pixelFont);
        sortBadge.setTextColor(Color.parseColor("#E6FFFFFF"));
        sortBadge.setTextSize(15);
        sortBadge.setPadding(dp(10), dp(4), dp(10), dp(4));
        sortBadge.setBackground(roundedBox("#66000000", 6, "#55FFFFFF", 1));

        libHeader.addView(drawerTitle);
        libHeader.addView(sortBadge);
        libContent.addView(libHeader);

        LinearLayout ps4Split = new LinearLayout(this);
        ps4Split.setOrientation(LinearLayout.HORIZONTAL);
        ps4Split.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout sidebar = new LinearLayout(this);
        sidebar.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(dp(98), LinearLayout.LayoutParams.MATCH_PARENT);
        sbLp.rightMargin = dp(10);
        sidebar.setLayoutParams(sbLp);

        tabAll = makeSidebarTab("All", "all");
        tabGames = makeSidebarTab("Games", "games");
        tabApps = makeSidebarTab("Apps", "apps");
        sidebar.addView(tabAll);
        sidebar.addView(tabGames);
        sidebar.addView(tabApps);

        View sbSpacer = new View(this);
        sbSpacer.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        sidebar.addView(sbSpacer);

        TextView backupBtn = new TextView(this);
        backupBtn.setText("Backup\nSaves");
        backupBtn.setTypeface(pixelBold);
        backupBtn.setTextColor(Color.parseColor(cAccent));
        backupBtn.setTextSize(14);
        backupBtn.setGravity(Gravity.CENTER);
        backupBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        backupBtn.setBackground(roundedBox("#22000000", 8, "#55F2C94C", 1));
        LinearLayout.LayoutParams bkLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bkLp.bottomMargin = dp(4);
        backupBtn.setLayoutParams(bkLp);
        backupBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                backupAllSaves();
            }
        });
        sidebar.addView(backupBtn);

        ScrollView gridScroll = new ScrollView(this);
        gridScroll.setVerticalScrollBarEnabled(false);
        gridScroll.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        allAppsGrid = new GridLayout(this);
        allAppsGrid.setColumnCount(2);
        gridScroll.addView(allAppsGrid);

        ps4Split.addView(sidebar);
        ps4Split.addView(gridScroll);
        libContent.addView(ps4Split);

        allAppsDrawer.addView(libBg);
        allAppsDrawer.addView(libScrim);
        allAppsDrawer.addView(libContent);
        root.addView(allAppsDrawer);

        // Wii Curved Bottom Console Bar
        GradientDrawable dockBg = new GradientDrawable();
        dockBg.setColor(Color.parseColor(cDock));
        float r = dp(24);
        dockBg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        dockBg.setStroke(dp(1), Color.parseColor(cStroke));

        LinearLayout wiiDock = new LinearLayout(this);
        wiiDock.setOrientation(LinearLayout.HORIZONTAL);
        wiiDock.setGravity(Gravity.CENTER_VERTICAL);
        wiiDock.setBackground(dockBg);
        wiiDock.setElevation(dp(8));
        wiiDock.setPadding(dp(16), dp(10), dp(16), dp(12));

        TextView btnApps = makeCircleButton("Apps", cCard, cText, cStroke);
        btnApps.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleAllApps();
            }
        });

        LinearLayout centerClock = new LinearLayout(this);
        centerClock.setOrientation(LinearLayout.VERTICAL);
        centerClock.setGravity(Gravity.CENTER);
        centerClock.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        dockClockText = new TextView(this);
        dockClockText.setTypeface(pixelBold);
        dockClockText.setTextColor(Color.parseColor(cText));
        dockClockText.setTextSize(26);
        dockClockText.setGravity(Gravity.CENTER);
        dockClockText.setIncludeFontPadding(false);

        dockDateText = new TextView(this);
        dockDateText.setTypeface(pixelFont);
        dockDateText.setTextColor(Color.parseColor(cMuted));
        dockDateText.setTextSize(15);
        dockDateText.setGravity(Gravity.CENTER);

        centerClock.addView(dockClockText);
        centerClock.addView(dockDateText);

        TextView btnAdd = makeCircleButton("+", cAccent, cPillText, cAccent);
        LinearLayout.LayoutParams addBtnLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        addBtnLp.rightMargin = dp(8);
        btnAdd.setLayoutParams(addBtnLp);
        btnAdd.setTextSize(24);
        btnAdd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAddAppDialog();
            }
        });

        FrameLayout btnSettings = new FrameLayout(this);
        btnSettings.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        btnSettings.setBackground(roundedBox(cCard, 99, cStroke, 1));
        btnSettings.setElevation(dp(2));
        ImageView cogIcon = new ImageView(this);
        cogIcon.setImageResource(R.drawable.ic_cog);
        cogIcon.setColorFilter(Color.parseColor(cText));
        cogIcon.setLayoutParams(new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        btnSettings.addView(cogIcon);
        btnSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) {}
            }
        });

        wiiDock.addView(btnApps);
        wiiDock.addView(centerClock);
        wiiDock.addView(btnAdd);
        wiiDock.addView(btnSettings);
        root.addView(wiiDock);

        // Custom Floating Console Toast Overlay
        toastBanner = new TextView(this);
        toastBanner.setTypeface(pixelBold);
        toastBanner.setTextColor(Color.parseColor(cText));
        toastBanner.setTextSize(16);
        toastBanner.setGravity(Gravity.CENTER);
        toastBanner.setPadding(dp(18), dp(10), dp(18), dp(10));
        toastBanner.setBackground(roundedBox(cCardHi, 99, cStrokeActive, 2));
        toastBanner.setElevation(dp(12));
        toastBanner.setVisibility(View.GONE);
        FrameLayout.LayoutParams tbLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tbLp.bottomMargin = dp(86);
        toastBanner.setLayoutParams(tbLp);

        // Boot Splash Overlay (Landscape, runs once per device boot/restart)
        bootOverlay = new FrameLayout(this);
        bootOverlay.setBackgroundColor(Color.parseColor("#0E0B09"));
        bootOverlay.setVisibility(View.GONE);
        bootOverlay.setClickable(true);
        bootOverlay.setElevation(dp(20));

        ImageView bootBg = new ImageView(this);
        bootBg.setImageResource(R.drawable.boot_bg);
        bootBg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bootBg.setAlpha(0.45f);
        bootBg.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout bootTextCol = new LinearLayout(this);
        bootTextCol.setOrientation(LinearLayout.VERTICAL);
        bootTextCol.setGravity(Gravity.CENTER_HORIZONTAL);
        bootTextCol.setPadding(dp(24), dp(36), dp(24), dp(24));
        bootTextCol.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        TextView bootTitle = new TextView(this);
        bootTitle.setText("Welcome back Dion");
        bootTitle.setTypeface(pixelBold);
        bootTitle.setTextColor(Color.parseColor("#FFF6DC"));
        bootTitle.setTextSize(34);
        bootTitle.setGravity(Gravity.CENTER);
        bootTitle.setShadowLayer(8f, 0f, 3f, Color.BLACK);

        bootSubtitle = new TextView(this);
        bootSubtitle.setText("Roundtable booting.");
        bootSubtitle.setTypeface(pixelFont);
        bootSubtitle.setTextColor(Color.parseColor("#E5B54F"));
        bootSubtitle.setTextSize(22);
        bootSubtitle.setGravity(Gravity.CENTER);
        bootSubtitle.setPadding(0, dp(8), 0, 0);
        bootSubtitle.setShadowLayer(6f, 0f, 2f, Color.BLACK);

        bootTextCol.addView(bootTitle);
        bootTextCol.addView(bootSubtitle);

        bootOverlay.addView(bootBg);
        bootOverlay.addView(bootTextCol);

        // Drop-to-remove zone (visible only while dragging a channel tile)
        dropRemoveZone = new TextView(this);
        dropRemoveZone.setText("Drop here to remove");
        dropRemoveZone.setTypeface(pixelBold);
        dropRemoveZone.setTextColor(Color.WHITE);
        dropRemoveZone.setTextSize(16);
        dropRemoveZone.setGravity(Gravity.CENTER);
        dropRemoveZone.setPadding(dp(20), dp(12), dp(20), dp(12));
        dropRemoveZone.setBackground(roundedBox(cDanger, 99, "#FFFFFF", 1));
        dropRemoveZone.setElevation(dp(14));
        dropRemoveZone.setVisibility(View.GONE);
        FrameLayout.LayoutParams drLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        drLp.bottomMargin = dp(86);
        dropRemoveZone.setLayoutParams(drLp);
        dropRemoveZone.setOnDragListener(new View.OnDragListener() {
            @Override
            public boolean onDrag(View v, DragEvent event) {
                switch (event.getAction()) {
                    case DragEvent.ACTION_DRAG_ENTERED:
                        v.setScaleX(1.08f);
                        v.setScaleY(1.08f);
                        return true;
                    case DragEvent.ACTION_DRAG_EXITED:
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                        return true;
                    case DragEvent.ACTION_DROP:
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                        Object local = event.getLocalState();
                        if (local instanceof String) {
                            String draggedPkg = (String) local;
                            confirmRemovePinned(draggedPkg, getAppLabel(draggedPkg));
                        }
                        return true;
                    case DragEvent.ACTION_DRAG_ENDED:
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                        v.setVisibility(View.GONE);
                        return true;
                    default:
                        return true;
                }
            }
        });

        outer.addView(root);
        outer.addView(toastBanner);
        outer.addView(dropRemoveZone);
        outer.addView(bootOverlay);
        setContentView(outer);
    }

    private TextView makeCircleButton(String label, String bgHex, String textHex, String strokeHex) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTypeface(pixelBold);
        tv.setTextColor(Color.parseColor(textHex));
        tv.setTextSize(16);
        tv.setGravity(Gravity.CENTER);
        tv.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        tv.setBackground(roundedBox(bgHex, 99, strokeHex, 1));
        tv.setElevation(dp(2));
        return tv;
    }

    private void updateClock() {
        Date now = new Date();
        dockClockText.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(now));
        dockDateText.setText(new SimpleDateFormat("EEE  d/M", Locale.getDefault()).format(now));
    }

    private void updateSystemStats() {
        StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
        long freeStorageGb = stat.getAvailableBytes() / (1024L * 1024L * 1024L);
        memText.setText(String.format(Locale.US, "Free %d GB", freeStorageGb));

        String battStr = batteryLevel >= 0
            ? String.format(Locale.US, "%d%% %.0f°C", batteryLevel, batteryTemp)
            : "--%";
        battText.setText(battStr);
    }

    private List<String> getPinnedPackages() {
        String raw = prefs.getString(KEY_PINNED, DEFAULT_PINNED);
        List<String> list = new ArrayList<String>();
        for (String s : raw.split(",")) {
            String trimmed = s.trim();
            if (!trimmed.isEmpty() && !list.contains(trimmed)) {
                list.add(trimmed);
            }
        }
        return list;
    }

    private void savePinnedPackages(List<String> pkgs) {
        prefs.edit().putString(KEY_PINNED, TextUtils.join(",", pkgs)).apply();
    }

    private void refreshChannelGrid() {
        channelGrid.removeAllViews();
        PackageManager pm = getPackageManager();
        List<String> pinned = getPinnedPackages();

        for (int i = 0; i < pinned.size(); i++) {
            final String pkg = pinned.get(i);
            if (pm.getLaunchIntentForPackage(pkg) == null) continue;

            String appName = pkg;
            Drawable appIcon = null;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                appName = pm.getApplicationLabel(ai).toString();
                appIcon = pm.getApplicationIcon(ai);
            } catch (Exception ignored) {}

            final String finalName = appName;

            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setBackground(channelTileBg(cCard, cDock, cStroke, 1));
            tile.setElevation(dp(2));
            tile.setPadding(dp(8), dp(12), dp(8), dp(10));

            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = dp(106);
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            lp.setMargins(dp(5), dp(5), dp(5), dp(5));
            tile.setLayoutParams(lp);

            ImageView icon = new ImageView(this);
            if (appIcon != null) icon.setImageDrawable(appIcon);
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(48), dp(48));
            iLp.bottomMargin = dp(6);
            icon.setLayoutParams(iLp);

            TextView label = new TextView(this);
            label.setText(appName);
            label.setTypeface(pixelBold);
            label.setTextColor(Color.parseColor(cText));
            label.setTextSize(15);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            tile.addView(icon);
            tile.addView(label);

            tile.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launchApp(pkg, finalName);
                }
            });

            tile.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    dropRemoveZone.setVisibility(View.VISIBLE);
                    v.startDragAndDrop(null, new View.DragShadowBuilder(v), pkg, 0);
                    return true;
                }
            });

            tile.setOnDragListener(new View.OnDragListener() {
                @Override
                public boolean onDrag(View v, DragEvent event) {
                    switch (event.getAction()) {
                        case DragEvent.ACTION_DRAG_STARTED:
                            return true;
                        case DragEvent.ACTION_DRAG_ENTERED:
                            v.setBackground(channelTileBg(cCardHi, cCardHi, cStrokeActive, 3));
                            return true;
                        case DragEvent.ACTION_DRAG_EXITED:
                            v.setBackground(channelTileBg(cCard, cDock, cStroke, 1));
                            return true;
                        case DragEvent.ACTION_DROP:
                            v.setBackground(channelTileBg(cCard, cDock, cStroke, 1));
                            Object local = event.getLocalState();
                            if (local instanceof String) {
                                String fromPkg = (String) local;
                                if (!fromPkg.equals(pkg)) {
                                    List<String> list = getPinnedPackages();
                                    int fromIdx = list.indexOf(fromPkg);
                                    int toIdx = list.indexOf(pkg);
                                    if (fromIdx >= 0 && toIdx >= 0) {
                                        list.remove(fromIdx);
                                        list.add(toIdx, fromPkg);
                                        savePinnedPackages(list);
                                        refreshChannelGrid();
                                        showConsoleToast("Order updated");
                                    }
                                }
                            }
                            return true;
                        case DragEvent.ACTION_DRAG_ENDED:
                            v.setBackground(channelTileBg(cCard, cDock, cStroke, 1));
                            dropRemoveZone.setVisibility(View.GONE);
                            return true;
                        default:
                            return true;
                    }
                }
            });

            channelGrid.addView(tile);
        }

        int remainder = channelGrid.getChildCount() % 3;
        if (channelGrid.getChildCount() > 0 && remainder != 0) {
            for (int pad = 0; pad < 3 - remainder; pad++) {
                View padView = new View(this);
                GridLayout.LayoutParams spLp = new GridLayout.LayoutParams();
                spLp.width = 0;
                spLp.height = dp(1);
                spLp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                spLp.setMargins(dp(5), 0, dp(5), 0);
                padView.setLayoutParams(spLp);
                channelGrid.addView(padView);
            }
        }
    }

    private String getAppLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    private void confirmRemovePinned(final String pkg, final String name) {
        createSwalDialog(
            "Remove Channel?",
            "Remove " + name + " from Roundtable Channels?",
            null,
            "Remove",
            cDanger,
            new Runnable() {
                @Override
                public void run() {
                    List<String> pinned = getPinnedPackages();
                    pinned.remove(pkg);
                    savePinnedPackages(pinned);
                    refreshChannelGrid();
                    showConsoleToast("Removed " + name);
                }
            }
        ).show();
    }

    private static class AppChoice {
        final String pkg;
        final String label;
        final Drawable icon;
        AppChoice(String pkg, String label, Drawable icon) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
        }
    }

    private void showAddAppDialog() {
        final PackageManager pm = getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> all = pm.queryIntentActivities(mainIntent, 0);

        final List<String> pinned = getPinnedPackages();
        final List<AppChoice> choices = new ArrayList<AppChoice>();

        Collections.sort(all, new Comparator<ResolveInfo>() {
            @Override
            public int compare(ResolveInfo a, ResolveInfo b) {
                return a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString());
            }
        });

        for (ResolveInfo ri : all) {
            String pkg = ri.activityInfo.packageName;
            if (getPackageName().equals(pkg) || pinned.contains(pkg)) continue;
            choices.add(new AppChoice(pkg, ri.loadLabel(pm).toString(), ri.loadIcon(pm)));
        }

        if (choices.isEmpty()) {
            showConsoleToast("All apps are already on Home");
            return;
        }

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);

        final Dialog[] holder = new Dialog[1];
        for (final AppChoice item : choices) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(roundedBox(cDock, 12, cStroke, 1));
            row.setPadding(dp(12), dp(9), dp(12), dp(9));
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = dp(6);
            row.setLayoutParams(rLp);

            ImageView iv = new ImageView(this);
            iv.setImageDrawable(item.icon);
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(34), dp(34));
            iLp.rightMargin = dp(12);
            iv.setLayoutParams(iLp);

            TextView tv = new TextView(this);
            tv.setText(item.label);
            tv.setTypeface(pixelBold);
            tv.setTextColor(Color.parseColor(cText));
            tv.setTextSize(17);

            row.addView(iv);
            row.addView(tv);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (holder[0] != null) holder[0].dismiss();
                    pinned.add(item.pkg);
                    savePinnedPackages(pinned);
                    refreshChannelGrid();
                    showConsoleToast("Pinned " + item.label);
                }
            });
            list.addView(row);
        }

        sv.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(360)));
        holder[0] = createSwalDialog("Add Channel", "Pick an app to pin on Home", sv, null, cAccent, null);
        holder[0].show();
        if (sv.getLayoutParams() != null) {
            sv.getLayoutParams().height = dp(340);
        }
    }

    private static class RomEntry {
        final String tag;
        final String baseName;
        final File saveFile;
        final String launchPkg;
        final String launchName;
        RomEntry(String tag, String baseName, File saveFile, String launchPkg, String launchName) {
            this.tag = tag;
            this.baseName = baseName;
            this.saveFile = saveFile;
            this.launchPkg = launchPkg;
            this.launchName = launchName;
        }
    }

    private void scanRomsInDir(File dir, String ext, String tag, String launchPkg, String launchName,
                               List<RomEntry> out) {
        if (dir == null || !dir.exists()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!f.isFile()) continue;
            String name = f.getName();
            if (!name.toLowerCase(Locale.US).endsWith(ext)) continue;
            String base = name.substring(0, name.length() - ext.length());
            File sav = new File(dir, base + ".sav");
            File dsv = new File(dir, base + ".dsv");
            File myBoySav = new File(Environment.getExternalStorageDirectory(),
                "Android/data/com.fastemulator.gba/files/save/" + base + ".sav");
            File activeSav = sav.exists() ? sav : (dsv.exists() ? dsv : (myBoySav.exists() ? myBoySav : null));
            out.add(new RomEntry(tag, base, activeSav, launchPkg, launchName));
        }
    }

    private void refreshGbaStats() {
        gbaListContainer.removeAllViews();
        File sd = Environment.getExternalStorageDirectory();
        List<RomEntry> entries = new ArrayList<RomEntry>();
        scanRomsInDir(new File(sd, "GBA"), ".gba", "GBA", "com.pokedaisy.app", "PokeDaisy", entries);
        scanRomsInDir(new File(sd, "NDS"), ".nds", "NDS", "me.magnum.melonds", "melonDS", entries);
        scanRomsInDir(new File(sd, "Download"), ".nds", "NDS", "me.magnum.melonds", "melonDS", entries);

        Collections.sort(entries, new Comparator<RomEntry>() {
            @Override
            public int compare(RomEntry a, RomEntry b) {
                int t = a.tag.compareTo(b.tag);
                return t != 0 ? t : a.baseName.compareToIgnoreCase(b.baseName);
            }
        });

        int saveCount = 0;
        int ndsCount = 0;
        SimpleDateFormat fmt = new SimpleDateFormat("MMM d, HH:mm", Locale.getDefault());

        for (final RomEntry entry : entries) {
            if ("NDS".equals(entry.tag)) ndsCount++;
            if (entry.saveFile != null) saveCount++;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(5), 0, dp(5));

            TextView nameTv = new TextView(this);
            nameTv.setText("[" + entry.tag + "] " + entry.baseName);
            nameTv.setTypeface(pixelBold);
            nameTv.setTextColor(Color.parseColor(cText));
            nameTv.setTextSize(17);
            nameTv.setSingleLine(true);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);

            TextView metaTv = new TextView(this);
            metaTv.setTypeface(pixelFont);
            if (entry.saveFile != null) {
                metaTv.setText(String.format(Locale.US, "Save %d KB  •  %s",
                    entry.saveFile.length() / 1024, fmt.format(new Date(entry.saveFile.lastModified()))));
                metaTv.setTextColor(Color.parseColor(cGreen));
            } else {
                metaTv.setText("No save yet");
                metaTv.setTextColor(Color.parseColor(cMuted));
            }
            metaTv.setTextSize(15);

            row.addView(nameTv);
            row.addView(metaTv);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launchApp(entry.launchPkg, entry.launchName);
                }
            });
            gbaListContainer.addView(row);
        }

        if (ndsCount == 0) {
            TextView hintTv = new TextView(this);
            hintTv.setText("[NDS] Put .nds ROMs in /sdcard/NDS");
            hintTv.setTypeface(pixelFont);
            hintTv.setTextColor(Color.parseColor(cMuted));
            hintTv.setTextSize(15);
            hintTv.setPadding(0, dp(6), 0, dp(2));
            hintTv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launchApp("me.magnum.melonds", "melonDS");
                }
            });
            gbaListContainer.addView(hintTv);
        }

        gbaCountText.setText(String.format(Locale.US, "%d ROMs / %d Saves", entries.size(), saveCount));
    }

    private List<String> getNoteLines() {
        String raw = prefs.getString(KEY_NOTES, "- [ ] Catch shiny in Radical Red\nhttps://pokedaisy.com");
        List<String> lines = new ArrayList<String>();
        for (String line : raw.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) lines.add(trimmed);
        }
        return lines;
    }

    private void saveNoteLines(List<String> lines) {
        String joined = TextUtils.join("\n", lines);
        prefs.edit().putString(KEY_NOTES, joined).apply();
        syncNotesToMarkdown(joined);
    }

    private void syncNotesToMarkdown(String content) {
        try {
            File vault = new File(Environment.getExternalStorageDirectory(), "Documents/GameDeckVault");
            if (!vault.exists()) vault.mkdirs();
            File md = new File(vault, "GameDeckNotes.md");
            FileOutputStream fos = new FileOutputStream(md, false);
            fos.write(("# GameDeck Notes\n\n" + content + "\n").getBytes(StandardCharsets.UTF_8));
            fos.close();
        } catch (Exception ignored) {}
    }

    private void refreshNotes() {
        if (notesListContainer == null) return;
        notesListContainer.removeAllViews();
        final List<String> lines = getNoteLines();

        if (lines.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Tap + Note to add a to-do or link (syncs to Documents/GameDeckVault)");
            empty.setTypeface(pixelFont);
            empty.setTextColor(Color.parseColor(cMuted));
            empty.setTextSize(15);
            notesListContainer.addView(empty);
            return;
        }

        for (int i = 0; i < lines.size(); i++) {
            final int idx = i;
            final String line = lines.get(i);
            final boolean isUrl = line.startsWith("http://") || line.startsWith("https://");
            final boolean isDone = line.startsWith("- [x] ") || line.startsWith("- [X] ");

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));

            TextView tv = new TextView(this);
            tv.setText(line);
            tv.setTypeface(pixelFont);
            tv.setTextSize(16);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            if (isUrl) {
                tv.setTextColor(Color.parseColor(cAccent));
            } else if (isDone) {
                tv.setTextColor(Color.parseColor(cMuted));
                tv.setPaintFlags(tv.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            } else {
                tv.setTextColor(Color.parseColor(cText));
            }

            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (isUrl) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(line)));
                        } catch (Exception ignored) {}
                    } else {
                        String updated;
                        if (line.startsWith("- [ ] ")) {
                            updated = "- [x] " + line.substring(6);
                        } else if (isDone) {
                            updated = "- [ ] " + line.substring(6);
                        } else {
                            updated = "- [x] " + line;
                        }
                        lines.set(idx, updated);
                        saveNoteLines(lines);
                        refreshNotes();
                        showConsoleToast(isDone ? "Marked active" : "Marked done");
                    }
                }
            });

            TextView delBtn = new TextView(this);
            delBtn.setText("×");
            delBtn.setTypeface(pixelBold);
            delBtn.setTextColor(Color.parseColor(cDanger));
            delBtn.setTextSize(18);
            delBtn.setGravity(Gravity.CENTER);
            delBtn.setBackground(roundedBox(cDock, 99, cStroke, 1));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(28), dp(28));
            dLp.leftMargin = dp(8);
            delBtn.setLayoutParams(dLp);
            delBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    createSwalDialog(
                        "Delete Note?",
                        line,
                        null,
                        "Delete",
                        cDanger,
                        new Runnable() {
                            @Override
                            public void run() {
                                lines.remove(idx);
                                saveNoteLines(lines);
                                refreshNotes();
                                showConsoleToast("Note deleted");
                            }
                        }
                    ).show();
                }
            });

            row.addView(tv);
            row.addView(delBtn);
            notesListContainer.addView(row);
        }
    }

    private void showAddNoteDialog() {
        final EditText input = new EditText(this);
        input.setHint("- [ ] Beat Elite Four or https://...");
        input.setTypeface(pixelFont);
        input.setTextColor(Color.parseColor(cText));
        input.setHintTextColor(Color.parseColor(cMuted));
        input.setTextSize(17);
        input.setBackground(roundedBox(cDock, 12, cStroke, 1));
        input.setPadding(dp(14), dp(12), dp(14), dp(12));

        createSwalDialog(
            "Add Note / Link",
            "Saves to home & Documents/GameDeckVault/GameDeckNotes.md",
            input,
            "Save",
            cAccent,
            new Runnable() {
                @Override
                public void run() {
                    String txt = input.getText().toString().trim();
                    if (!txt.isEmpty()) {
                        if (!txt.startsWith("http://") && !txt.startsWith("https://") && !txt.startsWith("- [")) {
                            txt = "- [ ] " + txt;
                        }
                        List<String> lines = getNoteLines();
                        lines.add(txt);
                        saveNoteLines(lines);
                        refreshNotes();
                        showConsoleToast("Note saved");
                    }
                }
            }
        ).show();
    }

    private void openInObsidian() {
        String content = TextUtils.join("\n", getNoteLines());
        syncNotesToMarkdown(content);
        if (getPackageManager().getLaunchIntentForPackage("md.obsidian") != null) {
            try {
                Uri uri = Uri.parse("obsidian://new?name=GameDeckNotes&content=" + Uri.encode("# GameDeck Notes\n\n" + content));
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
                return;
            } catch (Exception ignored) {}
            launchApp("md.obsidian", "Obsidian");
        } else {
            createSwalDialog(
                "Obsidian Not Installed",
                "Notes synced to Documents/GameDeckVault/GameDeckNotes.md. Open Play Store to install Obsidian?",
                null,
                "Play Store",
                cAccent,
                new Runnable() {
                    @Override
                    public void run() {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=md.obsidian")));
                        } catch (Exception ignored) {}
                    }
                }
            ).show();
        }
    }

    private TextView makeSidebarTab(String label, final String filterKey) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTypeface(pixelBold);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(16);
        tv.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                currentLibFilter = filterKey;
                populatePs4Library();
            }
        });
        return tv;
    }

    private boolean isGamePackage(PackageManager pm, ResolveInfo ri) {
        try {
            ApplicationInfo ai = ri.activityInfo.applicationInfo;
            if ((ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0) return true;
            if (android.os.Build.VERSION.SDK_INT >= 26 && ai.category == ApplicationInfo.CATEGORY_GAME) return true;
        } catch (Exception ignored) {}
        String pkg = ri.activityInfo.packageName;
        return pkg.contains("pokedaisy") || pkg.contains("fastemulator") || pkg.contains("SkyEmu")
            || pkg.contains("melonds") || pkg.contains("pkforge") || pkg.contains("balatro")
            || pkg.contains("roblox") || pkg.contains("growtopia") || pkg.contains("nextgen");
    }

    private void toggleAllApps() {
        if (allAppsDrawer.getVisibility() == View.VISIBLE) {
            allAppsDrawer.setVisibility(View.GONE);
            mainScroll.setVisibility(View.VISIBLE);
            return;
        }
        populatePs4Library();
        mainScroll.setVisibility(View.GONE);
        allAppsDrawer.setVisibility(View.VISIBLE);
    }

    private void populatePs4Library() {
        allAppsGrid.removeAllViews();
        final PackageManager pm = getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(mainIntent, 0);
        Collections.sort(apps, new Comparator<ResolveInfo>() {
            @Override
            public int compare(ResolveInfo a, ResolveInfo b) {
                return a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString());
            }
        });

        int totalCount = 0;
        int gameCount = 0;
        int appCount = 0;
        List<ResolveInfo> filtered = new ArrayList<ResolveInfo>();

        for (ResolveInfo ri : apps) {
            String pkg = ri.activityInfo.packageName;
            if (getPackageName().equals(pkg)) continue;
            totalCount++;
            boolean isGame = isGamePackage(pm, ri);
            if (isGame) gameCount++; else appCount++;

            if ("all".equals(currentLibFilter)
                || ("games".equals(currentLibFilter) && isGame)
                || ("apps".equals(currentLibFilter) && !isGame)) {
                filtered.add(ri);
            }
        }

        tabAll.setText("All  " + totalCount);
        tabGames.setText("Games  " + gameCount);
        tabApps.setText("Apps  " + appCount);

        tabAll.setBackground("all".equals(currentLibFilter) ? roundedBox("#88000000", 6, "#FFFFFFFF", 2) : null);
        tabGames.setBackground("games".equals(currentLibFilter) ? roundedBox("#88000000", 6, "#FFFFFFFF", 2) : null);
        tabApps.setBackground("apps".equals(currentLibFilter) ? roundedBox("#88000000", 6, "#FFFFFFFF", 2) : null);

        for (final ResolveInfo ri : filtered) {
            final String pkg = ri.activityInfo.packageName;
            final String label = ri.loadLabel(pm).toString();

            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER_HORIZONTAL);
            tile.setBackground(roundedBox("#B8191514", 10, "#44FFFFFF", 1));
            tile.setPadding(dp(8), dp(12), dp(8), dp(10));

            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = dp(104);
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            tile.setLayoutParams(lp);

            ImageView icon = new ImageView(this);
            icon.setImageDrawable(ri.loadIcon(pm));
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(48), dp(48));
            iLp.bottomMargin = dp(6);
            icon.setLayoutParams(iLp);

            TextView tv = new TextView(this);
            tv.setText(label);
            tv.setTypeface(pixelFont);
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(15);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            tile.addView(icon);
            tile.addView(tv);
            tile.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launchApp(pkg, label);
                }
            });
            allAppsGrid.addView(tile);
        }
    }

    private int copySavesFromDir(File srcDir, File destDir) {
        if (srcDir == null || !srcDir.exists()) return 0;
        File[] files = srcDir.listFiles();
        if (files == null) return 0;
        int count = 0;
        byte[] buf = new byte[8192];
        for (File f : files) {
            if (!f.isFile()) continue;
            String lower = f.getName().toLowerCase(Locale.US);
            boolean isSave = lower.endsWith(".sav") || lower.endsWith(".dsv") || lower.matches(".*\\.st[0-9]$");
            if (!isSave) continue;
            try {
                File out = new File(destDir, f.getName());
                FileInputStream in = new FileInputStream(f);
                FileOutputStream os = new FileOutputStream(out, false);
                int len;
                while ((len = in.read(buf)) > 0) {
                    os.write(buf, 0, len);
                }
                in.close();
                os.close();
                count++;
            } catch (Exception ignored) {}
        }
        return count;
    }

    private void backupAllSaves() {
        File sd = Environment.getExternalStorageDirectory();
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File dest = new File(sd, "Documents/SaveBackups/" + stamp);
        if (!dest.exists()) dest.mkdirs();

        int total = 0;
        total += copySavesFromDir(new File(sd, "GBA"), dest);
        total += copySavesFromDir(new File(sd, "NDS"), dest);
        total += copySavesFromDir(new File(sd, "Download"), dest);
        total += copySavesFromDir(new File(sd, "Android/data/com.fastemulator.gba/files/save"), dest);

        if (total > 0) {
            showConsoleToast("Backed up " + total + " saves to Documents/SaveBackups/" + stamp);
        } else {
            dest.delete();
            showConsoleToast("No save files found to backup");
        }
    }

    private boolean isCurrentDisplayHd() {
        try {
            Point sz = new Point();
            getWindowManager().getDefaultDisplay().getRealSize(sz);
            int minSide = Math.min(sz.x, sz.y);
            return minSide > 0 && minSide <= 800;
        } catch (Exception e) {
            return false;
        }
    }

    private void setDisplayMode(int width, int height, int density, String toastMsg) {
        try {
            Class<?> wmgClass = Class.forName("android.view.WindowManagerGlobal");
            Object wm = wmgClass.getMethod("getWindowManagerService").invoke(null);
            wm.getClass().getMethod("setForcedDisplaySize", int.class, int.class, int.class)
                .invoke(wm, 0, width, height);
            try {
                wm.getClass().getMethod("setForcedDisplayDensityForUser", int.class, int.class, int.class)
                    .invoke(wm, 0, density, 0);
            } catch (Exception ignored) {}
            try {
                ContentResolver.setMasterSyncAutomatically(false);
            } catch (Exception ignored) {}
            showConsoleToast(toastMsg);
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    recreate();
                }
            }, 350);
        } catch (Exception e) {
            showConsoleToast("Tap Screen resolution -> " + (width <= 800 ? "HD+" : "FHD+ (1080x2220)"));
            try {
                startActivity(new Intent(Settings.ACTION_DISPLAY_SETTINGS));
            } catch (Exception ignored) {}
        }
    }

    private void launchApp(String pkg, String name) {
        Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
        if (intent != null) {
            startActivity(intent);
        } else {
            showConsoleToast(name + " not found");
        }
    }
}
