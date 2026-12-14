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
        title.setText("MW 키매퍼 v0.7");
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

        // 조종 방법 설명 (모드 선택 없음: 함선이 기본, 헬기는 출격/복귀)
        TextView howTo = new TextView(this);
        howTo.setText("조종 방법\n"
                + "• 기본은 🚢 함선 조종입니다. 따로 모드를 고를 필요 없어요.\n"
                + "• E를 누르면 헬기가 출격하고 헬기 조종으로 바뀌고, "
                + "헬기에서 E를 다시 누르면 함선으로 복귀합니다.\n"
                + "• 헬기가 격추됐거나 상태가 어긋나면 F2로 함선/헬기 상태를 맞춰주세요.");
        howTo.setTextSize(16f);
        howTo.setPadding(0, dp(6), 0, dp(6));
        root.addView(howTo);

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
            finish(); // 팝업 창이 게임 위에 남지 않게 닫습니다.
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
        editHint.setText("위치 맞추기: 함선 점과 헬기 점이 한 화면에 같이 나와요. "
                + "점마다 'W 속도+', '1 헬기 무기1'처럼 키 이름이 붙어 있으니, "
                + "실제 게임 버튼 위치로 드래그하고 다 되면 화면 아래 큰 ▶ 시작하기를 누르세요. "
                + "점이 많으면 위쪽 전체/함선만/헬기만 칩으로 걸러서 볼 수 있어요.\n"
                + "함선마다 무장이 달라서 무기 점은 1~7까지 넉넉히 뒀어요. "
                + "없는 무장은 점을 안 맞춰도 되고, 그 키를 안 누르면 됩니다.");
        root.addView(editHint);

        // 자동 업데이트
        TextView updateTitle = new TextView(this);
        updateTitle.setText("업데이트 확인");
        updateTitle.setTextSize(18f);
        updateTitle.setPadding(0, dp(16), 0, dp(2));
        root.addView(updateTitle);

        updateStatus = new TextView(this);
        updateStatus.setText("현재 버전 v" + Updater.currentVersionName(this));
        root.addView(updateStatus);

        TextView updateNote = new TextView(this);
        updateNote.setText("※ Play 프로텍트가 접근성 앱의 자동 업데이트 설치도 차단해서, "
                + "새 버전은 APK를 받아 수동으로 덮어 설치해야 합니다. "
                + "아래 확인 버튼은 새 버전이 있는지만 알려줍니다.");
        root.addView(updateNote);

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

        Config.migrateSensitivityV07(this);
        Config.migrateSensitivityV08(this);
        Config.migrateSensitivityV21(this);
        sensText = new TextView(this);
        sensText.setPadding(0, dp(14), 0, 0);
        root.addView(sensText);

        SeekBar sensBar = new SeekBar(this);
        // v0.8: 슬라이더 상한 10.0 -> 40.0
        sensBar.setMax(3990);
        sensBar.setProgress(Math.max(0, Math.min(3990, (int) (Config.sensitivity(this) * 100) - 10)));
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
        sb.append("• F3 시작/끄기, F2 함선/헬기 상태 보정 (탭 없이 상태만)\n");
        sb.append("• E 헬기 출격/함선 복귀 (조종 상태도 같이 전환)\n");
        sb.append("• 화면 위 MW 버튼: 탭=시작/끄기, 길게=위치 맞추기\n\n");
        sb.append("[🚢 함선 점 — 기본 조종]\n");
        for (Config.PointDef p : Config.SHIP_POINTS) {
            sb.append("• ").append(p.label()).append("\n");
        }
        sb.append("• Space 함선 사격 (좌클릭 점과 같음), F 소모품2\n\n");
        sb.append("[🚁 헬기 점 — E 출격 후 조종]\n");
        for (Config.PointDef p : Config.HELI_POINTS) {
            sb.append("• ").append(p.label()).append("\n");
        }
        sb.append("\n없는 무장은 그 키를 안 누르면 됩니다.");
        return sb.toString();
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
        finish(); // 팝업 창이 게임 위에 남지 않게 닫습니다.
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
        sensText.setText("마우스 감도: " + String.format("%.2f", value)
                + "x (v0.9 기본 18.00x, 과하면 낮춰주세요)");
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
                    stateLabel = "플레이 중 — "
                            + (Config.MODE_HELI.equals(MapperService.instance.currentMode())
                                    ? "🚁 헬기 조종 중" : "🚢 함선 조종 중")
                            + " (MW 끄기 버튼/F3으로 끄기)";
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
