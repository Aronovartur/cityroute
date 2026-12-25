package com.cityroute.core

import kotlin.math.hypot

/** The part of a picture to keep, as fractions of its width and height. */
data class CropBox(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    enum class Grip { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, INSIDE }

    /** What a finger at ([x], [y]) takes hold of; [reachX] and [reachY] are how near a corner counts. */
    fun grip(x: Float, y: Float, reachX: Float, reachY: Float): Grip? {
        val corners = listOf(
            Grip.TOP_LEFT to (left to top), Grip.TOP_RIGHT to (right to top),
            Grip.BOTTOM_LEFT to (left to bottom), Grip.BOTTOM_RIGHT to (right to bottom),
        )
        val (grip, distance) = corners.map { (g, c) -> g to hypot((x - c.first) / reachX, (y - c.second) / reachY) }
            .minBy { it.second }
        return if (distance <= 1) grip else Grip.INSIDE.takeIf { x in left..right && y in top..bottom }
    }

    fun drag(grip: Grip, dx: Float, dy: Float): CropBox {
        if (grip == Grip.INSIDE) {
            val x = dx.coerceIn(-left, 1 - right)
            val y = dy.coerceIn(-top, 1 - bottom)
            return CropBox(left + x, top + y, right + x, bottom + y)
        }
        val onLeft = grip == Grip.TOP_LEFT || grip == Grip.BOTTOM_LEFT
        val onTop = grip == Grip.TOP_LEFT || grip == Grip.TOP_RIGHT
        return CropBox(
            if (onLeft) (left + dx).coerceIn(0f, right - SMALLEST) else left,
            if (onTop) (top + dy).coerceIn(0f, bottom - SMALLEST) else top,
            if (onLeft) right else (right + dx).coerceIn(left + SMALLEST, 1f),
            if (onTop) bottom else (bottom + dy).coerceIn(top + SMALLEST, 1f),
        )
    }

    private companion object { const val SMALLEST = 0.1f }
}
