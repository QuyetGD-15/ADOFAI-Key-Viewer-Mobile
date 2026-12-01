package com.quyetgd.keyvieweroverlay

object SharedTouchData {
    class TouchPoint(@Volatile var x: Float = -1f, @Volatile var y: Float = -1f, @Volatile var isActive: Boolean = false)

    val lock = Any()

    // Khởi tạo sẵn vùng nhớ cho 10 điểm chạm, không cấp phát thêm lúc runtime
    val points = Array(10) { TouchPoint() }

    @Volatile var invalidateCallback: (() -> Unit)? = null // Gọi để ép vẽ lại ngay lập tức

    fun copyActivePoints(outX: FloatArray, outY: FloatArray): Int {
        var count = 0
        for (i in points.indices) {
            val pt = points[i]
            if (pt.isActive && count < outX.size) {
                outX[count] = pt.x
                outY[count] = pt.y
                count++
            }
        }
        return count
    }
}