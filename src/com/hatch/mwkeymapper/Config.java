package com.hatch.mwkeymapper;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** 좌표/설정 저장. 좌표는 화면 전체 기준 0~1 정규화 값입니다. */
public final class Config {
    public static final String MODE_SHIP = "ship";
    public static final String MODE_HELI = "heli";

    // 점 그룹 (편집 모드 색상 구분)
    public static final int GROUP_MOVE = 0;   // 이동: 파랑
    public static final int GROUP_WEAPON = 1; // 무기: 빨강/주황
    public static final int GROUP_OTHER = 2;  // 기타: 초록

    private static final String PREFS = "mw_keymapper";

    public static final class PointDef {
        public final String context; // MODE_SHIP 또는 MODE_HELI (점이 속한 조종 상태)
        public final String id;
        public final String key;   // 누르는 키 (예: "W", "1", "좌클릭")
        public final String name;  // 동작 이름 (예: "속도+")
        public final int group;
        public final float defX;
        public final float defY;

        PointDef(String context, String id, String key, String name, int group, float defX, float defY) {
            this.context = context;
            this.id = id;
            this.key = key;
            this.name = name;
            this.group = group;
            this.defX = defX;
            this.defY = defY;
        }

        /** 점 옆에 표시되는 라벨. 예: "W 속도+" */
        public String label() {
            return key + " " + name;
        }
    }

    // 기본값: 사용자가 준 HUD 스크린샷(검은 여백 제외 게임 화면 기준)에서 환산한 시작값.
    // 실제 탭 S8 HUD와 다를 수 있어 편집 모드에서 드래그로 맞출 수 있습니다.
    // 함선마다 무장이 달라서 무기 슬롯을 1~7까지 넉넉히 뒀습니다.
    // 없는 무장은 점을 안 맞춰도 되고, 그 키를 안 누르면 됩니다.
    public static final List<PointDef> SHIP_POINTS = new ArrayList<>();
    public static final List<PointDef> HELI_POINTS = new ArrayList<>();

    static {
        // ---- 함선 점 (19개, 기본 조종) ----
        // v0.6: 실기기 함선 HUD 스크린샷(2048x955) 기준 좌표로 교정.
        // 위/아래 셰브론 = 속도 단계, 좌/우 화살표 = 조타.
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "throttleUp", "W", "스로틀 위로", GROUP_MOVE, 0.135f, 0.625f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "throttleDown", "S", "스로틀 아래로", GROUP_MOVE, 0.135f, 0.805f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "rudderLeft", "A/Ctrl+A", "좌타", GROUP_MOVE, 0.038f, 0.710f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "rudderRight", "D/Ctrl+D", "우타", GROUP_MOVE, 0.237f, 0.710f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "weapon1", "1", "함선 무기1", GROUP_WEAPON, 0.852f, 0.652f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "weapon2", "2", "함선 무기2", GROUP_WEAPON, 0.809f, 0.786f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "weapon3", "3", "함선 무기3", GROUP_WEAPON, 0.841f, 0.920f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "weapon4", "4", "함선 무기4", GROUP_WEAPON, 0.929f, 0.920f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "weapon5", "5", "함선 무기5", GROUP_WEAPON, 0.790f, 0.855f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "weapon6", "6", "함선 무기6", GROUP_WEAPON, 0.715f, 0.700f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "weapon7", "7", "함선 무기7", GROUP_WEAPON, 0.655f, 0.620f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "fire", "좌클릭", "함선 사격", GROUP_WEAPON, 0.882f, 0.786f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "binoculars", "Shift", "함선 쌍안경", GROUP_OTHER, 0.779f, 0.670f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "view", "Q", "함선 시점", GROUP_OTHER, 0.739f, 0.908f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "heli", "E", "헬기 출격", GROUP_OTHER, 0.790f, 0.920f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "aircraft", "R", "항공기 출격", GROUP_OTHER, 0.929f, 0.855f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "consumable1", "Z", "소모품1", GROUP_OTHER, 0.110f, 0.494f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "consumable2", "X", "소모품2", GROUP_OTHER, 0.178f, 0.494f));
        SHIP_POINTS.add(new PointDef(MODE_SHIP, "consumable3", "C", "소모품3", GROUP_OTHER, 0.246f, 0.494f));

        // ---- 헬기 점 (15개, 함선에서 출격한 보조 기체) ----
        HELI_POINTS.add(new PointDef(MODE_HELI, "joystick", "WASD", "헬기 조이스틱", GROUP_MOVE, 0.191f, 0.902f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "weapon1", "1", "헬기 무기1", GROUP_WEAPON, 0.852f, 0.670f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "weapon2", "2", "헬기 무기2", GROUP_WEAPON, 0.809f, 0.786f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "weapon3", "3", "헬기 무기3", GROUP_WEAPON, 0.841f, 0.920f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "weapon4", "4", "헬기 무기4", GROUP_WEAPON, 0.929f, 0.920f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "weapon5", "5", "헬기 무기5", GROUP_WEAPON, 0.790f, 0.855f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "weapon6", "6", "헬기 무기6", GROUP_WEAPON, 0.715f, 0.700f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "weapon7", "7", "헬기 무기7", GROUP_WEAPON, 0.655f, 0.620f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "fire", "좌클릭", "헬기 사격", GROUP_WEAPON, 0.882f, 0.786f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "binoculars", "Shift", "헬기 쌍안경", GROUP_OTHER, 0.779f, 0.670f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "view", "Q", "헬기 시점", GROUP_OTHER, 0.739f, 0.908f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "flare", "Space", "헬기 플레어", GROUP_OTHER, 0.478f, 0.914f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "returnShip", "E", "함선 복귀", GROUP_OTHER, 0.725f, 0.226f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "altitudeUp", "R", "고도+", GROUP_MOVE, 0.963f, 0.470f));
        HELI_POINTS.add(new PointDef(MODE_HELI, "altitudeDown", "F", "고도-", GROUP_MOVE, 0.963f, 0.545f));
    }

    private Config() {
    }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<PointDef> pointsFor(String mode) {
        return MODE_HELI.equals(mode) ? HELI_POINTS : SHIP_POINTS;
    }

    /** 통합 프로필: 함선 점 + 헬기 점 전부 (편집 화면에서 한 번에 배치). */
    public static List<PointDef> allPoints() {
        List<PointDef> all = new ArrayList<>(SHIP_POINTS);
        all.addAll(HELI_POINTS);
        return all;
    }

    public static String mode(Context ctx) {
        return prefs(ctx).getString("mode", MODE_SHIP);
    }

    public static void setMode(Context ctx, String mode) {
        prefs(ctx).edit().putString("mode", mode).apply();
    }

    /** v0.21 기본 마우스 감도 = 실효 배율 그대로. v0.20까지는 여기에
     * 3.2배와 가속이 더 붙어 실효 50~100배라 정확도가 없었습니다. */
    public static final float DEFAULT_SENSITIVITY = 5.0f;

    public static float sensitivity(Context ctx) {
        return prefs(ctx).getFloat("sensitivity", DEFAULT_SENSITIVITY);
    }

    /**
     * v0.7 1회 마이그레이션: 저장된 감도가 없거나 구 기본값 수준(<=2.0)이면
     * 새 기본값 4.5로 올립니다. 사용자가 직접 높게 맞춰둔 값은 유지합니다.
     */
    public static boolean migrateSensitivityV07(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        if (sp.getBoolean("v07_sensitivity_migrated", false)) {
            return false;
        }
        boolean changed = false;
        SharedPreferences.Editor e = sp.edit();
        if (!sp.contains("sensitivity") || sp.getFloat("sensitivity", 0f) <= 2.0f) {
            e.putFloat("sensitivity", 4.5f);
            changed = true;
        }
        e.putBoolean("v07_sensitivity_migrated", true).apply();
        return changed;
    }

    /**
     * v0.8 1회 마이그레이션: 저장된 감도가 구 범위(<=10.0, v0.7 슬라이더 상한)면
     * 새 기본값 18.0으로 올립니다. 사용자가 그보다 높게 맞춰둔 값은 유지합니다.
     */
    public static boolean migrateSensitivityV08(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        if (sp.getBoolean("v08_sensitivity_migrated", false)) {
            return false;
        }
        boolean changed = false;
        SharedPreferences.Editor e = sp.edit();
        if (!sp.contains("sensitivity") || sp.getFloat("sensitivity", 0f) <= 10.0f) {
            e.putFloat("sensitivity", DEFAULT_SENSITIVITY);
            changed = true;
        }
        e.putBoolean("v08_sensitivity_migrated", true).apply();
        return changed;
    }

    /**
     * v0.7 1회 마이그레이션: 함선 WASD 점 4개를 사용자가 옮긴 값 포함해
     * 실기기 HUD 기준 좌표로 무조건 강제 재배치합니다. 무기 등 다른 점은 유지.
     */
    public static boolean forceShipMovementPointsV07(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        if (sp.getBoolean("v07_movement_forced", false)) {
            return false;
        }
        SharedPreferences.Editor e = sp.edit();
        String[] ids = {"throttleUp", "throttleDown", "rudderLeft", "rudderRight"};
        for (String id : ids) {
            for (PointDef def : SHIP_POINTS) {
                if (def.id.equals(id)) {
                    e.putFloat(MODE_SHIP + "_" + id + "_x", def.defX)
                            .putFloat(MODE_SHIP + "_" + id + "_y", def.defY);
                    break;
                }
            }
        }
        e.putBoolean("v07_movement_forced", true).apply();
        return true;
    }

    /** v0.21 1회 마이그레이션: 감도를 새 기준 기본값 5.0으로 맞춥니다. */
    public static boolean migrateSensitivityV21(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        if (sp.getBoolean("v21_sensitivity_migrated", false)) {
            return false;
        }
        sp.edit().putFloat("sensitivity", DEFAULT_SENSITIVITY)
                .putBoolean("v21_sensitivity_migrated", true).apply();
        return true;
    }

    public static void setSensitivity(Context ctx, float value) {
        prefs(ctx).edit().putFloat("sensitivity", value).apply();
    }

    public static boolean invertX(Context ctx) {
        return prefs(ctx).getBoolean("invertX", false);
    }

    public static boolean invertY(Context ctx) {
        return prefs(ctx).getBoolean("invertY", false);
    }

    public static void setInvert(Context ctx, boolean x, boolean y) {
        prefs(ctx).edit().putBoolean("invertX", x).putBoolean("invertY", y).apply();
    }

    /**
     * v0.1 좌표 마이그레이션: v0.1에서는 함선 무기3 점이 헬기 출격을,
     * 무기4 점이 항공기를 겸했습니다. v0.2의 새 heli/aircraft 점에 저장값이
     * 없으면 v0.1에서 맞춰둔 weapon3/weapon4 좌표를 그대로 이어받습니다.
     * 그 외 기존 점은 id가 같아 저장 좌표가 그대로 유지됩니다.
     */
    private static String legacyIdFor(String mode, String id) {
        if (MODE_SHIP.equals(mode)) {
            if ("heli".equals(id)) return "weapon3";
            if ("aircraft".equals(id)) return "weapon4";
        }
        return null;
    }

    /** @return {x, y} 정규화 좌표 */
    public static float[] point(Context ctx, String mode, String id) {
        PointDef def = null;
        for (PointDef p : pointsFor(mode)) {
            if (p.id.equals(id)) {
                def = p;
                break;
            }
        }
        float dx = def != null ? def.defX : 0.5f;
        float dy = def != null ? def.defY : 0.5f;
        SharedPreferences sp = prefs(ctx);
        String xKey = mode + "_" + id + "_x";
        String yKey = mode + "_" + id + "_y";
        if (!sp.contains(xKey)) {
            String legacy = legacyIdFor(mode, id);
            if (legacy != null && sp.contains(mode + "_" + legacy + "_x")) {
                xKey = mode + "_" + legacy + "_x";
                yKey = mode + "_" + legacy + "_y";
            }
        }
        float x = sp.getFloat(xKey, dx);
        float y = sp.getFloat(yKey, dy);
        return new float[]{clamp01(x), clamp01(y)};
    }

    public static void setPoint(Context ctx, String mode, String id, float x, float y) {
        prefs(ctx).edit()
                .putFloat(mode + "_" + id + "_x", clamp01(x))
                .putFloat(mode + "_" + id + "_y", clamp01(y))
                .apply();
    }

    /**
     * v0.6 1회 마이그레이션: 함선 WASD 점이 구 기본값 그대로이거나
     * A 좌타 점이 화면 극단 왼쪽(x&lt;0.02)에 있으면 실기기 HUD 기준
     * 새 기본 좌표로 재배치합니다. 무기 등 다른 점은 건드리지 않고,
     * 사용자가 직접 맞춘 WASD 점(구 기본값과 다른 위치)도 유지합니다.
     *
     * @return 실제로 재배치한 점이 있으면 true
     */
    public static boolean migrateShipMovementPoints(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        if (sp.getBoolean("v06_movement_migrated", false)) {
            return false;
        }
        // {id, 구 기본 x, 구 기본 y}
        Object[][] oldDefaults = {
                {"throttleUp", 0.184f, 0.652f},
                {"throttleDown", 0.184f, 0.932f},
                {"rudderLeft", 0.072f, 0.786f},
                {"rudderRight", 0.274f, 0.786f},
        };
        boolean changed = false;
        SharedPreferences.Editor e = sp.edit();
        for (Object[] row : oldDefaults) {
            String id = (String) row[0];
            float oldX = (Float) row[1];
            float oldY = (Float) row[2];
            String xKey = MODE_SHIP + "_" + id + "_x";
            String yKey = MODE_SHIP + "_" + id + "_y";
            if (!sp.contains(xKey) || !sp.contains(yKey)) {
                continue; // 저장값 없음 -> 새 기본값이 자동 적용됨
            }
            float x = sp.getFloat(xKey, oldX);
            float y = sp.getFloat(yKey, oldY);
            boolean atOldDefault = Math.abs(x - oldX) < 0.01f && Math.abs(y - oldY) < 0.01f;
            boolean extremeLeft = "rudderLeft".equals(id) && x < 0.02f;
            if (atOldDefault || extremeLeft) {
                for (PointDef def : SHIP_POINTS) {
                    if (def.id.equals(id)) {
                        e.putFloat(xKey, def.defX).putFloat(yKey, def.defY);
                        changed = true;
                        break;
                    }
                }
            }
        }
        e.putBoolean("v06_movement_migrated", true).apply();
        return changed;
    }

    public static void resetPoints(Context ctx) {
        SharedPreferences.Editor e = prefs(ctx).edit();
        for (String mode : new String[]{MODE_SHIP, MODE_HELI}) {
            for (PointDef p : pointsFor(mode)) {
                e.remove(mode + "_" + p.id + "_x").remove(mode + "_" + p.id + "_y");
            }
        }
        e.apply();
    }

    static float clamp01(float v) {
        return Math.max(0.01f, Math.min(0.99f, v));
    }
}
