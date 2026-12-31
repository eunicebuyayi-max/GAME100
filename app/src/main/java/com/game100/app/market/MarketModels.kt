package com.game100.app.market

data class Candle(val openTime: String, val open: Double, val high: Double, val low: Double, val close: Double, val isOpen: Boolean = false)
data class RangeBox(val top: Double, val bottom: Double, val middle: Double, val atr: Double) { val size: Double get() = top - bottom }
enum class Direction { BUY, SELL }
enum class PairStatus { WAITING_RANGE, IN_RANGE, SWEEP_HIGH_SELL_WATCH, SWEEP_LOW_BUY_WATCH, M1_ENTRY_FORMING, SIGNAL, RANGE_BROKEN, DATA_OFFLINE, MARKET_CLOSED }
data class GameSignal(val pair: String, val direction: Direction, val entry: Double, val stopLoss: Double, val takeProfit1: Double, val takeProfit2: Double, val range: RangeBox, val sweepWick: Double, val score: Int, val createdAtEpochMs: Long)
data class PairSnapshot(val pair: String, val price: Double?, val range: RangeBox?, val status: PairStatus, val signal: GameSignal? = null, val detail: String = "")
