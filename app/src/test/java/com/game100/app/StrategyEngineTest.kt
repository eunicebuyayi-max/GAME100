package com.game100.app

import com.game100.app.market.*
import com.game100.app.strategy.StrategyEngine
import org.junit.Assert.*
import org.junit.Test

class StrategyEngineTest {
    private val range = RangeBox(100.0, 90.0, 95.0, 2.0)
    @Test fun m15HighSweepRequiresCloseInside() {
        val r = StrategyEngine.detectM15Sweep(Candle("t",99.0,102.0,98.0,99.0), range, 1000)
        assertEquals(PairStatus.SWEEP_HIGH_SELL_WATCH, r.status)
        assertEquals(Direction.SELL, r.watch?.direction)
    }
    @Test fun closeOutsideIsBreakout() {
        val r = StrategyEngine.detectM15Sweep(Candle("t",99.0,102.0,98.0,101.0), range, 1000)
        assertEquals(PairStatus.RANGE_BROKEN, r.status)
        assertNull(r.watch)
    }
    @Test fun formingCandleCannotTrigger() {
        val w = StrategyEngine.Watch(Direction.SELL, range, 102.0, 100000)
        val r = StrategyEngine.detectM1Entry("XAUUSD", Candle("t",99.0,101.0,98.0,99.0,true), w, 2000, 90)
        assertNull(r.signal)
    }
    @Test fun m1SweepCloseInsideCreatesSell() {
        val w = StrategyEngine.Watch(Direction.SELL, range, 102.0, 100000)
        val r = StrategyEngine.detectM1Entry("XAUUSD", Candle("t",99.0,101.0,97.0,98.0), w, 2000, 85)
        assertEquals(Direction.SELL, r.signal?.direction)
    }
    @Test fun m15LowSweepCreatesBuyWatch() {
        val r = StrategyEngine.detectM15Sweep(Candle("t",91.0,92.0,88.0,91.0), range, 1000)
        assertEquals(PairStatus.SWEEP_LOW_BUY_WATCH, r.status)
        assertEquals(Direction.BUY, r.watch?.direction)
    }
    @Test fun m1LowSweepCloseInsideCreatesBuy() {
        val w = StrategyEngine.Watch(Direction.BUY, range, 88.0, 100000)
        val r = StrategyEngine.detectM1Entry("GBPUSD", Candle("t",91.0,93.0,89.0,92.0), w, 2000, 85)
        assertEquals(Direction.BUY, r.signal?.direction)
    }
    @Test fun m1CloseOutsideCancelsWatch() {
        val w = StrategyEngine.Watch(Direction.SELL, range, 102.0, 100000)
        val r = StrategyEngine.detectM1Entry("XAUUSD", Candle("t",99.0,101.0,98.0,101.0), w, 2000, 85)
        assertEquals(PairStatus.RANGE_BROKEN, r.status)
        assertNull(r.signal)
    }
    @Test fun midpointReachedCancelsLateEntry() {
        val w = StrategyEngine.Watch(Direction.SELL, range, 102.0, 100000)
        val r = StrategyEngine.detectM1Entry("XAUUSD", Candle("t",96.0,101.0,94.9,94.9), w, 2000, 85)
        assertNull(r.signal)
    }
    @Test fun duplicateSignalForSameRangeIsBlocked() {
        val w = StrategyEngine.Watch(Direction.SELL, range, 102.0, 100000)
        val r = StrategyEngine.detectM1Entry("XAUUSD", Candle("t",99.0,101.0,97.0,98.0), w, 2000, 90, signalAlreadyUsed = true)
        assertNull(r.signal)
    }
    @Test fun tinyRangeIsFilteredByAtr() {
        val r = StrategyEngine.buildRange(listOf(Candle("t",90.0,90.5,90.0,90.2)), atr = 2.0)
        assertNull(r)
    }
    @Test fun insufficientTp1DistanceRejectsSignal() {
        val w = StrategyEngine.Watch(Direction.SELL, range, 102.0, 100000)
        val r = StrategyEngine.detectM1Entry("XAUUSD", Candle("t",99.0,101.0,94.8,95.1), w, 2000, 90)
        assertNull(r.signal)
    }
    @Test fun expiredWatchDoesNotSignal() {
        val w = StrategyEngine.Watch(Direction.BUY, range, 88.0, 1000)
        val r = StrategyEngine.detectM1Entry("EURUSD", Candle("t",92.0,93.0,88.0,92.0), w, 2000, 90)
        assertNull(r.signal)
    }
}
