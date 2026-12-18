# MAHLIN Crypto AI 2.0
Native Android / Java. Android SDK 34, JDK 17, Gradle 8.7. Public market data only; no account keys or trades.
- Binance active USDT spot markets: 24h gain/loss, liquidity via quote volume, searchable symbols, seven-coin watchlist.
- Binance closed-candle RSI 14, EMA 20/50, MACD 12/26/9, 20-bar historical support/resistance and relative volume on 15m, 1h, 4h, daily. Rule count 0-7 is not a forecast or a probability.
- Tabdeal documented public exchangeInfo/trades: IRT and USDT market discovery and one-symbol latest trade on demand. No Tabdeal historical candle or full 24h ranking endpoint in the official spot docs. Binance data is labeled separately.
- Opt-in JobScheduler alerts, roughly 15 minutes or more depending on Android scheduling, max one notification per coin per four hours. Foreground watch/market refresh every minute when enabled. No guaranteed delivery.
- APK is a debug build; different CI signing key may require uninstall of the previous debug version. Never disable Play Protect.
Sources: https://docs.tabdeal.org/ and https://developers.binance.com/en/docs/products/spot/rest-api
Unit tests: gradle testDebugUnitTest. Build: gradle assembleDebug.
