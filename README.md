# GAME100
**Sweep The Range. Take The Turn.**

Signal-only Android app: M15 range liquidity sweep and M1 closed-candle entry confirmation. Manual MT5 trading only. No broker connection, auto-trading, login, payments, or profit guarantee.

## Markets
XAUUSD, GBPUSD, EURUSD. Each pair will have an independent setting.

## Strategy rules
- Only closed M15/M1 candles may trigger logic; forming candles are ignored.
- M15 wick beyond a range followed by a close inside creates a watch.
- A candle close outside the range is a breakout and cancels the watch.
- M1 must sweep the same range boundary and close back inside.
- A watch expires after 60 minutes; midpoint reached before entry cancels late entry.
- One signal per range and minimum score 60 by default.
- TP1 is the range midpoint; TP2 is the opposite range boundary. SL includes a 0.15 ATR buffer beyond the sweep extreme.
- Missing, stale, malformed, or unconfirmed data must never generate a signal.

## Market data
BiQuote REST API (no API key): https://biquote.io/api/{symbol} and https://biquote.io/api/{symbol}/ohlc?interval=1m or 15m&limit=...
BiQuote is a broker/CFD feed; its prices may differ from the user's MT5 broker.

## Build
Use Android Studio and JDK 17. Run ./gradlew test and ./gradlew assembleDebug. APK output: app/build/outputs/apk/debug/app-debug.apk.

## Development status
This repository is under staged development. Strategy core and unit tests are committed first. Live-data parsing, Room history, foreground scanning, notifications, full settings, visual design, and end-to-end build validation remain before the app can be called ready for testing.
