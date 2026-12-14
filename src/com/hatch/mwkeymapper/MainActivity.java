package com.hatch.mwkeymapper;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.ViewGroup;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final String GAME_PACKAGE = "com.Shooter.ModernWarships";

    private TextView statusText;
    private TextView sensText;
    private Button shipBtn;
    private Button heliBtn;
    private TextView updateStatus;
    private Button allowUpdateBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("MW 키매퍼 v0.3");
        title.setTextSize(26f);
        root.addView(title);

        statusText = new TextView(this);
        statusText.setTextSize(18f);
        statusText.setPadding(0, dp(10), 0, dp(6));
        root.addView(statusText);

        Button accessibilityBtn = new Button(this);
        accessibilityBtn.setText("접근성 설정 열기 (MW 키매퍼 켜기)");
        accessibilityBtn.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        root.addView(accessibilityBtn, matchWrap());

        TextView restricted = new TextView(this);
        restricted.setText("※ 접근성 스위치가 회색이면: 설정 > 애플리케이션 > MW 키매퍼 > ⋮ > "
                + "'제한된 설정 허용'을 먼저 눌러주세요.");
        restricted.setPadding(0, dp(2), 0, dp(10));
        root.addView(restricted);

        // 모드 선택: 큰 버튼 2개
        TextView modeLabel = new TextView(this);
        modeLabel.setText("모드 선택");
        modeLabel.setTextSize(16f);
        root.addView(modeLabel);

        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        shipBtn = new Button(this);
        shipBtn.setText("🚢 함선");
        shipBtn.setTextSize(19f);
        shipBtn.setOnClickListener(v -> setMode(Config.MODE_SHIP));
        heliBtn = new Button(this);
        heliBtn.setText("🚁 헬기");
        heliBtn.setTextSize(19f);
        heliBtn.setOnClickListener(v -> setMode(Config.MODE_HELI));
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(
                0, dp(60), 1f);
        half.setMargins(0, dp(6), dp(6), dp(6));
        modeRow.addView(shipBtn, half);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(
                0, dp(60), 1f);
        half2.setMargins(dp(6), dp(6), 0, dp(6));
        modeRow.addView(heliBtn, half2);
        root.addView(modeRow, matchWrap());

        // 가장 큰 시작 버튼
        Button startBtn = new Button(this);
        startBtn.setText("🎮 게임 켜고 시작");
        startBtn.setTextSize(23f);
        startBtn.setTextColor(Color.WHITE);
        startBtn.setBackgroundColor(Color.rgb(22, 163, 74));
        startBtn.setOnClickListener(v -> startGame());
        LinearLayout.LayoutParams startParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(78));
        startParams.topMargin = dp(10);
        startParams.bottomMargin = dp(10);
        root.addView(startBtn, startParams);

        TextView startHint = new TextView(this);
        startHint.setText("게임이 켜지면 화면 위쪽 'MW 끄기' 버튼이나 F3으로 끌 수 있어요. "
                + "키보드가 없으면 화면 위 'MW 시작' 버튼만 눌러도 시작됩니다.");
        root.addView(startHint);

        // 보조 버튼: 위치 맞추기 / 끄기
        LinearLayout subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        Button editBtn = new Button(this);
        editBtn.setText("📍 위치 맞추기");
        editBtn.setTextSize(17f);
        editBtn.setOnClickListener(v -> {
            if (!requireService()) return;
            MapperService.instance.setState(MapperService.State.EDIT);
            Intent launch = getPackageManager().getLaunchIntentForPackage(GAME_PACKAGE);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
            }
            Toast.makeText(this, "게임 화면에서 점을 맞추세요. 다 되면 아래 ▶ 시작하기!",
                    Toast.LENGTH_LONG).show();
            refresh();
        });
        Button stopBtn = new Button(this);
        stopBtn.setText("⏹ 끄기");
        stopBtn.setTextSize(17f);
        stopBtn.setOnClickListener(v -> {
            if (!requireService()) return;
            MapperService.instance.setState(MapperService.State.OFF);
            refresh();
        });
        LinearLayout.LayoutParams sub1 = new LinearLayout.LayoutParams(0, dp(58), 1f);
        sub1.setMargins(0, dp(8), dp(6), dp(8));
        subRow.addView(editBtn, sub1);
        LinearLayout.LayoutParams sub2 = new LinearLayout.LayoutParams(0, dp(58), 1f);
        sub2.setMargins(dp(6), dp(8), 0, dp(8));
        subRow.addView(stopBtn, sub2);
        root.addView(subRow, matchWrap());

        TextView editHint = new TextView(this);
        editHint.setText("위치 맞추기: 점마다 'W 속도+'처럼 키 이름이 붙어 있어요. "
                + "점을 실제 게임 버튼 위치로 드래그하고, 다 되면 화면 아래 큰 ▶ 시작하기를 누르세요.\n"
                + "함선마다 무장이 달라서 무기 점은 1~7까지 넉넉히 뒀어요. "
                + "없는 무장은 점을 안 맞춰도 되고, 그 키를 안 누르면 됩니다.");
        root.addView(editHint);

        // 자동 업데이트
        TextView updateTitle = new TextView(this);
        updateTitle.setText("자동 업데이트");
        updateTitle.setTextSize(18f);
        updateTitle.setPadding(0, dp(16), 0, dp(2));
        root.addView(updateTitle);

        updateStatus = new TextView(this);
        updateStatus.setText("현재 버전 v" + Updater.currentVersionName(this));
        root.addView(updateStatus);

        CheckBox autoCheck = new CheckBox(this);
        autoCheck.setText("앱을 열 때 자동으로 업데이트 확인");
        autoCheck.setChecked(Updater.autoEnabled(this));
        autoCheck.setOnCheckedChangeListener((buttonView, isChecked) ->
                Updater.setAutoEnabled(this, isChecked));
        root.addView(autoCheck);

        Button checkUpdateBtn = new Button(this);
        checkUpdateBtn.setText("업데이트 확인");
        checkUpdateBtn.setOnClickListener(v ->
                Updater.checkAndUpdate(this, updateStatus, true));
        root.addView(checkUpdateBtn, matchWrap());

        allowUpdateBtn = new Button(this);
        allowUpdateBtn.setText("자동 업데이트 허용하기 (한 번만)");
        allowUpdateBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        });
        root.addView(allowUpdateBtn, matchWrap());

        sensText = new TextView(this);
        sensText.setPadding(0, dp(14), 0, 0);
        root.addView(sensText);

        SeekBar sensBar = new SeekBar(this);
        sensBar.setMax(290);
        sensBar.setProgress((int) (Config.sensitivity(this) * 100) - 10);
        sensBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float value = (progress + 10) / 100f;
                Config.setSensitivity(MainActivity.this, value);
                updateSensText(value);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        root.addView(sensBar, matchWrap());
        updateSensText(Config.sensitivity(this));

        // 키 표: 점 라벨과 똑같은 표기로 생성
        TextView mapping = new TextView(this);
        mapping.setTextSize(15f);
        mapping.setText(buildKeyTable());
        mapping.setPadding(0, dp(12), 0, 0);
        root.addView(mapping);

        Button resetBtn = new Button(this);
        resetBtn.setText("점 위치 기본값으로 초기화");
        resetBtn.setOnClickListener(v -> {
            Config.resetPoints(this);
            Toast.makeText(this, "점 위치를 기본값으로 되돌렸습니다.", Toast.LENGTH_SHORT).show();
        });
        root.addView(resetBtn, matchWrap());

        TextView warning = new TextView(this);
        warning.setText("\n⚠ 주의\n"
                + "• 플레이 중에는 터치스크린 조작이 게임에 전달되지 않습니다. "
                + "끄려면 F3 또는 화면 위 'MW 끄기' 버튼을 누르세요.\n"
                + "• 외부 키매핑 사용이 게임 정책상 허용되는지 보장할 수 없습니다. "
                + "계정 제재 가능성이 있으니 본인 책임으로 사용하세요.\n"
                + "• 마우스 포인터가 화면 끝에 닿으면 그 방향 조준이 멈춥니다.\n"
                + "• 인터넷은 자동 업데이트 확인에만 씁니다. 데이터 수집 없음, 매크로·자동사격 없음.");
        root.addView(warning);

        setContentView(scroll);
        refreshUpdateUi();
        if (Updater.autoEnabled(this)) {
            Updater.checkAndUpdate(this, updateStatus, false);
        }
    }

    private String buildKeyTable() {
        StringBuilder sb = new StringBuilder();
        sb.append("키 표 (점 라벨과 같은 이름)\n\n");
        sb.append("[공통]\n");
        sb.append("• 마우스 이동 — 조준/카메라\n");
        sb.append("• 좌클릭 사격 (누르고 있으면 반복), 우클릭/Shift 쌍안경\n");
        sb.append("• 휠 위/아래 — 무기1/무기2\n");
        sb.append("• F3 시작/끄기, F2 함선/헬기 바꾸기\n");
        sb.append("• 화면 위 MW 버튼: 탭=시작/끄기, 길게=위치 맞추기\n\n");
        sb.append("[🚢 함선 점]\n");
        for (Config.PointDef p : Config.SHIP_POINTS) {
            sb.append("• ").append(p.label()).append("\n");
        }
        sb.append("• Space 사격 (좌클릭 사격 점과 같음), F 소모품2\n\n");
        sb.append("[🚁 헬기 점]\n");
        for (Config.PointDef p : Config.HELI_POINTS) {
            sb.append("• ").append(p.label()).append("\n");
        }
        sb.append("\n없는 무장은 그 키를 안 누르면 됩니다.");
        return sb.toString();
    }

    private void setMode(String mode) {
        if (MapperService.instance != null
                && !mode.equals(MapperService.instance.currentMode())) {
            MapperService.instance.toggleMode();
        } else {
            Config.setMode(this, mode);
        }
        refresh();
    }

    private void startGame() {
        if (!requireService()) return;
        MapperService.instance.setState(MapperService.State.PLAY);
        Intent launch = getPackageManager().getLaunchIntentForPackage(GAME_PACKAGE);
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
        } else {
            Toast.makeText(this, "모던 워쉽을 찾지 못했어요. 게임을 직접 실행해주세요. "
                    + "키매핑은 켜져 있습니다.", Toast.LENGTH_LONG).show();
        }
        refresh();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams matchWrap() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(6);
        p.bottomMargin = dp(6);
        return p;
    }

    private boolean requireService() {
        if (MapperService.instance == null) {
            Toast.makeText(this, "먼저 접근성 설정에서 MW 키매퍼를 켜주세요.", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return false;
        }
        return true;
    }

    private void updateSensText(float value) {
        sensText.setText("마우스 감도: " + String.format("%.2f", value) + "x");
    }

    private boolean isAccessibilityEnabled() {
        String enabled = Settings.Secure.getString(
                getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabled)) {
            return false;
        }
        ComponentName expected = new ComponentName(this, MapperService.class);
        for (String part : enabled.split(":")) {
            ComponentName cn = ComponentName.unflattenFromString(part);
            if (expected.equals(cn)) {
                return true;
            }
        }
        return false;
    }

    private void refresh() {
        boolean enabled = isAccessibilityEnabled();
        String stateLabel = "꺼짐";
        if (MapperService.instance != null) {
            switch (MapperService.instance.getState()) {
                case PLAY:
                    stateLabel = "플레이 중 (MW 끄기 버튼/F3으로 끄기)";
                    break;
                case EDIT:
                    stateLabel = "위치 맞추는 중";
                    break;
                default:
                    stateLabel = "대기 중 (MW 시작 버튼으로 시작)";
            }
        }
        statusText.setText((enabled ? "✅ 접근성 켜짐" : "❌ 접근성 꺼짐 — 아래 버튼으로 켜주세요")
                + "\n현재 상태: " + stateLabel);
        boolean heli = Config.MODE_HELI.equals(Config.mode(this));
        shipBtn.setBackgroundColor(heli ? Color.rgb(229, 231, 235) : Color.rgb(37, 99, 235));
        shipBtn.setTextColor(heli ? Color.BLACK : Color.WHITE);
        shipBtn.setText(heli ? "🚢 함선" : "🚢 함선 ✓");
        heliBtn.setBackgroundColor(heli ? Color.rgb(37, 99, 235) : Color.rgb(229, 231, 235));
        heliBtn.setTextColor(heli ? Color.WHITE : Color.BLACK);
        heliBtn.setText(heli ? "🚁 헬기 ✓" : "🚁 헬기");
    }

    public void refreshUpdateUi() {
        if (allowUpdateBtn == null) {
            return;
        }
        boolean needsAllow = Build.VERSION.SDK_INT >= 26
                && !getPackageManager().canRequestPackageInstalls();
        allowUpdateBtn.setVisibility(needsAllow ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        refreshUpdateUi();
        Updater.installPendingIfAllowed(this, updateStatus);
    }
}
