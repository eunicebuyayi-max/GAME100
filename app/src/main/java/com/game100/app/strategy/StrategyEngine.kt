package com.game100.app.strategy

import com.game100.app.market.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Pure closed-candle strategy logic. The caller owns/persists watch and duplicate state. */
object StrategyEngine {
    data class Watch(val direction: Direction, val range: RangeBox, val sweepExtreme: Double, val expiresAtMs: Long)
    data class Evaluation(val watch: Watch?, val signal: GameSignal?, val status: PairStatus, val reason: String = "")

    fun atr(candles: List<Candle>, period: Int = 14): Double? {
        val closed = candles.filterNot { it.isOpen }
        if (closed.size < period + 1) return null
        return closed.zipWithNext().takeLast(period).map { (prev, cur) ->
            max(cur.high - cur.low, max(abs(cur.high - prev.close), abs(cur.low - prev.close)))
        }.average().takeIf { it.isFinite() && it > 0.0 }
    }

    fun buildRange(candles: List<Candle>, atr: Double, minAtr: Double = 0.5, maxAtr: Double = 3.0): RangeBox? {
        val c = candles.lastOrNull { !it.isOpen } ?: return null
        val size = c.high - c.low
        if (!size.isFinite() || size <= 0.0 || size < atr * minAtr || size > atr * maxAtr) return null
        return RangeBox(c.high, c.low, (c.high + c.low) / 2.0, atr)
    }

    fun detectM15Sweep(candle: Candle, range: RangeBox, nowMs: Long, watchMinutes: Long = 60): Evaluation {
        if (candle.isOpen) return Evaluation(null, null, PairStatus.IN_RANGE, "Forming candle ignored")
        if (candle.close > range.top || candle.close < range.bottom)
            return Evaluation(null, null, PairStatus.RANGE_BROKEN, "Closed outside range")
        return when {
            candle.high > range.top && candle.close < range.top ->
                Evaluation(Watch(Direction.SELL, range, candle.high, nowMs + watchMinutes * 60_000), null, PairStatus.SWEEP_HIGH_SELL_WATCH)
            candle.low < range.bottom && candle.close > range.bottom ->
                Evaluation(Watch(Direction.BUY, range, candle.low, nowMs + watchMinutes * 60_000), null, PairStatus.SWEEP_LOW_BUY_WATCH)
            else -> Evaluation(null, null, PairStatus.IN_RANGE)
        }
    }

    fun detectM1Entry(pair: String, candle: Candle, watch: Watch, nowMs: Long, score: Int,
        bufferAtr: Double = 0.15, minScore: Int = 60, signalAlreadyUsed: Boolean = false): Evaluation {
        if (candle.isOpen) return Evaluation(watch, null, PairStatus.M1_ENTRY_FORMING, "Forming M1 candle ignored")
        if (nowMs > watch.expiresAtMs) return Evaluation(null, null, PairStatus.IN_RANGE, "Sweep watch expired")
        if (candle.close > watch.range.top || candle.close < watch.range.bottom)
            return Evaluation(null, null, PairStatus.RANGE_BROKEN, "M1 closed outside range")
        if ((watch.direction == Direction.SELL && candle.close <= watch.range.middle) ||
            (watch.direction == Direction.BUY && candle.close >= watch.range.middle))
            return Evaluation(null, null, PairStatus.IN_RANGE, "Midpoint reached before entry")
        if (signalAlreadyUsed) return Evaluation(null, null, PairStatus.IN_RANGE, "One signal per range limit")
        val rejected = when (watch.direction) {
            Direction.SELL -> candle.high > watch.range.top && candle.close < watch.range.top
            Direction.BUY -> candle.low < watch.range.bottom && candle.close > watch.range.bottom
        }
        if (!rejected || score < minScore) return Evaluation(watch, null,
            if (watch.direction == Direction.SELL) PairStatus.SWEEP_HIGH_SELL_WATCH else PairStatus.SWEEP_LOW_BUY_WATCH,
            "No qualifying M1 close or score")
        val entry = candle.close
        val buffer = watch.range.atr * bufferAtr
        val sl = if (watch.direction == Direction.SELL) watch.sweepExtreme + buffer else watch.sweepExtreme - buffer
        val tp1 = watch.range.middle
        val tp2 = if (watch.direction == Direction.SELL) watch.range.bottom else watch.range.top
        val risk = abs(sl - entry)
        if (risk <= 0.0 || abs(entry - tp1) < risk * 0.5)
            return Evaluation(null, null, PairStatus.IN_RANGE, "TP1 distance below minimum risk filter")
        return Evaluation(null, GameSignal(pair, watch.direction, entry, sl, tp1, tp2, watch.range,
            watch.sweepExtreme, score.coerceIn(0,100), nowMs), PairStatus.SIGNAL)
    }

    fun strengthScore(wick: Double, atr: Double, closeInside: Double, body: Double, rangeAtr: Double, sessionBonus: Int = 0): Int {
        if (atr <= 0.0) return 0
        val a = (min(wick / atr, 1.0) * 30).toInt()
        val b = (min(closeInside / atr, 1.0) * 25).toInt()
        val c = (min(body / atr, 1.0) * 20).toInt()
        val d = if (rangeAtr in 0.5..2.0) 15 else 5
        return (a + b + c + d + sessionBonus.coerceIn(0,10)).coerceIn(0,100)
    }
}
