package com.github.mytv.music.ui.player

import androidx.compose.material3.MaterialShapes
import androidx.graphics.shapes.RoundedPolygon
import com.github.mytv.music.data.CoverShapeChoice

/** 设置里显示的名字。 */
val CoverShapeChoice.label: String
    get() = when (this) {
        CoverShapeChoice.Random -> "随机"
        CoverShapeChoice.Plain -> "无花瓣"
        CoverShapeChoice.Cookie12 -> "十二瓣"
        CoverShapeChoice.Cookie9 -> "九瓣"
        CoverShapeChoice.Cookie7 -> "七瓣"
        CoverShapeChoice.Sunny -> "太阳"
        CoverShapeChoice.SoftBurst -> "星芒"
        CoverShapeChoice.Clover8 -> "八叶"
    }

/** 对应的 MaterialShapes 原形；“随机”没有固定形状，切歌时由播放层抽取（[com.github.mytv.music.playback.NowPlayingShape]）。 */
val CoverShapeChoice.polygon: RoundedPolygon?
    get() = when (this) {
        CoverShapeChoice.Random -> null
        // 纯封面保留暂停态的圆角方形，完整显示原图、不裁花瓣
        CoverShapeChoice.Plain -> MaterialShapes.Square
        CoverShapeChoice.Cookie12 -> MaterialShapes.Cookie12Sided
        CoverShapeChoice.Cookie9 -> MaterialShapes.Cookie9Sided
        CoverShapeChoice.Cookie7 -> MaterialShapes.Cookie7Sided
        CoverShapeChoice.Sunny -> MaterialShapes.Sunny
        CoverShapeChoice.SoftBurst -> MaterialShapes.SoftBurst
        CoverShapeChoice.Clover8 -> MaterialShapes.Clover8Leaf
    }

/**
 * 暂停态统一用圆角方形看全图（形状会裁掉封面约一成的边角），不参与随机。
 * 用 getter 而不是初始化值：MaterialShapes 自己会缓存，也免得只用随机函数时提前构造多边形。
 */
val PausedCoverPolygon: RoundedPolygon get() = MaterialShapes.Square
