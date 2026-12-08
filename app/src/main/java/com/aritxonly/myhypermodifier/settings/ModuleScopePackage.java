package com.aritxonly.myhypermodifier;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Declared module targets shared by preset classification and the scope dashboard. */
public final class ModuleScopePackage {
    public static final String VOICE_ASSIST = "com.miui.voiceassist";
    public static final String PERSONAL_ASSISTANT = "com.miui.personalassistant";
    public static final String LAUNCHER = "com.miui.home";
    public static final String SETTINGS = "com.android.settings";
    public static final String SYSTEM_FRAMEWORK = "system";
    public static final String SYSTEM_UI = "com.android.systemui";
    public static final String PLUGIN = "miui.systemui.plugin";
    public static final String XMSF = "com.xiaomi.xmsf";
    public static final String INCALL_UI = "com.android.incallui";
    public static final String MILINK = "com.milink.service";
    public static final String XIAOMI_HEALTH = "com.mi.health";
    public static final String MI_MUSIC = "com.miui.player";
    public static final String MARKET = "com.xiaomi.market";
    public static final String MI_HOME = "com.xiaomi.smarthome";
    public static final String AMAP = "com.autonavi.minimap";
    public static final String XIAOMI_COMMUNITY = "com.xiaomi.vipaccount";
    public static final String SPOTIFY = "com.spotify.music";
    public static final String NIO = "cn.com.weilaihui3";
    public static final String ALIPAY = "com.eg.android.AlipayGphone";
    public static final String DOUYIN = "com.ss.android.ugc.aweme";
    public static final String DOUYIN_LITE = "com.ss.android.ugc.aweme.lite";
    public static final String KUAISHOU = "com.smile.gifmaker";
    public static final String KUAISHOU_LITE = "com.kuaishou.nebula";
    public static final String WECHAT = "com.tencent.mm";
    public static final String QQ = "com.tencent.mobileqq";
    public static final String QQ_MUSIC = "com.tencent.qqmusic";
    public static final String XIAOHONGSHU = "com.xingin.xhs";
    public static final String WEIBO = "com.sina.weibo";
    public static final String PINDUODUO = "com.xunmeng.pinduoduo";
    public static final String TAOBAO = "com.taobao.taobao";
    public static final String JINGDONG = "com.jingdong.app.mall";
    public static final String XIANYU = "com.taobao.idlefish";
    public static final String DOUYIN_MALL = "com.ss.android.ugc.livelite";
    public static final String CAINIAO = "com.cainiao.wireless";
    public static final String PILIPLUS = "com.example.piliplus";
    public static final String BILIBILI = "tv.danmaku.bili";
    public static final String CAMERA = "com.android.camera";
    public static final String MI_WALLPAPER = "com.miui.miwallpaper";

    /**
     * Targets owned by this standalone module. The gesture-handle "module" preset hides the
     * system pill only for these packages (plus system apps), so unrelated apps stay untouched.
     */
    public static final Set<String> PACKAGES = Set.of(SYSTEM_UI, PLUGIN, DOUYIN);

    /** Current recommended LSPosed scope — everything else is leftover. */
    public static final Set<String> RECOMMENDED_SCOPE = Set.of(SYSTEM_UI, DOUYIN);

    /**
     * Packages that older Mi Duo / SoftGlass builds injected (dock, desktop glass, camera).
     * Used to warn about leftover LSPosed checks and to prune stale prefs.
     */
    public static final Map<String, String> LEGACY_SCOPE_LABELS = legacyScopeLabels();

    public static final Set<String> LEGACY_SCOPE_PACKAGES = LEGACY_SCOPE_LABELS.keySet();

    private ModuleScopePackage() {}

    public static String labelFor(String packageName) {
        if (packageName == null) return "";
        String label = LEGACY_SCOPE_LABELS.get(packageName);
        if (label != null) return label;
        if (DOUYIN.equals(packageName)) return "抖音";
        if (SYSTEM_UI.equals(packageName)) return "系统界面";
        if (PLUGIN.equals(packageName)) return "系统界面插件";
        return packageName;
    }

    public static boolean isRecommendedScope(String packageName) {
        return packageName != null && RECOMMENDED_SCOPE.contains(packageName);
    }

    private static Map<String, String> legacyScopeLabels() {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put(ALIPAY, "支付宝");
        labels.put(MI_HOME, "米家");
        labels.put(AMAP, "高德地图");
        labels.put(BILIBILI, "哔哩哔哩");
        labels.put(TAOBAO, "淘宝");
        labels.put(JINGDONG, "京东");
        labels.put(QQ, "QQ");
        labels.put(QQ_MUSIC, "QQ音乐");
        labels.put(XIAOHONGSHU, "小红书");
        labels.put(WEIBO, "微博");
        labels.put(WECHAT, "微信");
        labels.put(LAUNCHER, "系统桌面");
        labels.put(CAMERA, "相机");
        labels.put(MI_WALLPAPER, "壁纸");
        labels.put(DOUYIN_LITE, "抖音极速版");
        labels.put(KUAISHOU, "快手");
        labels.put(KUAISHOU_LITE, "快手极速版");
        labels.put(PINDUODUO, "拼多多");
        labels.put(XIANYU, "闲鱼");
        labels.put(DOUYIN_MALL, "抖音商城");
        labels.put(CAINIAO, "菜鸟");
        labels.put(XIAOMI_HEALTH, "小米运动健康");
        labels.put(MI_MUSIC, "小米音乐");
        labels.put(MARKET, "应用商店");
        labels.put(XIAOMI_COMMUNITY, "小米社区");
        labels.put(SPOTIFY, "Spotify");
        labels.put(NIO, "蔚来");
        labels.put(PILIPLUS, "PiliPlus");
        return Collections.unmodifiableMap(labels);
    }
}
