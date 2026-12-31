# GAME100
**Sweep The Range. Take The Turn.**

GAME100 is a signal-only Android app for manual MT5 trading. It does not connect to a broker, place orders, or guarantee profits.

## Markets
- XAUUSD
- GBPUSD
- EURUSD

## Strategy
- M15 range uses the prior closed M15 candle, filtered by ATR size (0.5–3.0 ATR).
- A later closed M15 candle must wick outside the range and close back inside to create a 60-minute watch.
- A closed M1 candle must sweep the same range boundary and close back inside.
- Forming candles are ignored. A close outside the range cancels the setup.
- If live price reaches the midpoint before entry, the watch is cancelled.
- One signal is allowed per range; default minimum score is 60.
- Entry is the M1 close. Stop includes a 0.15 ATR buffer beyond the sweep extreme.
- TP1 is the range midpoint; TP2 is the opposite range boundary. TP1 notification instructs the trader to move SL to entry.

## Market data
BiQuote REST API (no API key):
- Quote: https://biquote.io/api/{symbol}?allowStale=false
- Candles: https://biquote.io/api/{symbol}/ohlc?interval=1m&limit=100
- M15 candles use interval=15m.

Candles are returned newest-first and include `openTime` and `isOpen`; GAME100 sorts them by UTC open time and ignores the forming candle. BiQuote is a broker/CFD feed, so prices may differ from the user's MT5 broker. A stale or missing quote must not create a signal.

## Android behaviour
- User-started foreground scanner, 10/15/30-second refresh options (default 15s).
- Pair enable/disable, minimum score, and optional London/New York local 08:00–17:00 session filter (off by default); settings are saved on device.
- Active M15 sweep watches survive service restarts; stale quotes and stale candles are rejected.
- STOP action in the persistent notification.
- Android notification permission requested on first launch.
- Signal history is stored in a local Room database, with delete, manual WIN/LOSS/SKIP outcome labels after TP2/SL, and CSV sharing.
- Signal notifications are high priority; TP1/TP2/SL are monitored against the latest quote.
- Manual MT5 only; the app never places trades.

Android may still restrict background execution if the user force-stops the app or device power policies restrict it. Keep GAME100's battery use unrestricted for more reliable background scanning.

## Build
Requires JDK 17 and Android SDK 35:
```bash
gradle test
gradle assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Verification status
The Android CI workflow runs unit tests and assembles a debug APK artifact. Strategy unit tests cover high/low sweeps, M1 confirmation, breakout cancellation, midpoint cancellation, expiry, duplicate blocking, ATR range filtering, and minimum TP1 risk distance. A successful CI build verifies compilation and unit tests only; a real Android device test is still required to verify live feed behaviour, notifications, and background execution.
