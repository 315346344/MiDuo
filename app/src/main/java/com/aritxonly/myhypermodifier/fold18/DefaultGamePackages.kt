package com.aritxonly.myhypermodifier.fold18

/**
 * Curated default package list used for both rotation and split exempt sets.
 *
 * Intentionally short and well-known; settings UI (later tasks) lets users edit.
 */
object DefaultGamePackages {
    val LIST: Set<String> = linkedSetOf(
        // Tencent
        "com.tencent.tmgp.sgame", // 王者荣耀
        "com.tencent.tmgp.pubgmhd", // 和平精英
        "com.tencent.lolm", // 英雄联盟手游
        "com.tencent.jkchess", // 金铲铲之战
        "com.tencent.tmgp.cf", // 穿越火线：枪战王者
        // miHoYo / HoYoverse
        "com.miHoYo.Yuanshen", // 原神
        "com.miHoYo.GenshinImpact",
        "com.miHoYo.Nap", // 绝区零
        "com.miHoYo.hkrpg", // 崩坏：星穹铁道
        // NetEase / Kuro / Hypergryph
        "com.netease.l22", // 逆水寒
        "com.netease.party", // 蛋仔派对
        "com.kurogame.mingchao", // 鸣潮
        "com.hypergryph.arknights", // 明日方舟
        "com.papegames.nn4cn", // 无限暖暖
    )
}
