# Ranking backtest: last 60 trading days

Buy setups averaged -0.08R per trade over 405 picks, better than the rest (-0.11R over 19200). The top 10 averaged -0.17R and trailed the average pick (-0.11R).

| Group | Picks | Target hit | Stopped | Timed out | Avg R | Total R |
|---|---:|---:|---:|---:|---:|---:|
| All picks | 19605 | 41% | 48% | 11% | -0.11 | -2211.5 |
| Buy setups | 405 | 20% | 75% | 5% | -0.08 | -31.3 |
| Not buy setups | 19200 | 42% | 47% | 11% | -0.11 | -2180.2 |
| Rank 1-10 | 585 | 18% | 76% | 6% | -0.17 | -98.2 |
| Rank 11-25 | 880 | 22% | 66% | 12% | -0.06 | -50.8 |
| Rank 26-50 | 1455 | 24% | 67% | 10% | -0.17 | -241.8 |
| Rank 51-100 | 2935 | 24% | 66% | 11% | -0.19 | -571.6 |
| Rank 101+ | 13750 | 49% | 40% | 11% | -0.09 | -1249.2 |
| Rank 1-10, buy setups only | 388 | 20% | 76% | 5% | -0.06 | -24.8 |
| Bursa | 8978 | 33% | 54% | 13% | -0.25 | -2262.8 |
| Bursa buy setups | 131 | 21% | 70% | 8% | +0.09 | +12.4 |
| US | 10627 | 48% | 43% | 9% | +0.00 | +51.3 |
| US buy setups | 274 | 19% | 78% | 3% | -0.16 | -43.7 |

33 picks are still within their 10-day window and are not counted yet.

- Each pick is bought at its pick-date close, with the app's stop (support − 0.25 × ATR) and target (resistance). Exits: the first level hit within 10 trading days, otherwise that day's close.
- A day that touches both levels counts as stopped out; a gap through a level exits at the open.
- R = result ÷ planned risk. Avg R above 0 means the group made money on average.
- Ranks are across Bursa and US stocks together; crypto is ranked on the phone and not included.
- Not investment advice: past results of a rule-based ranking don't predict future ones.
- Backtest: today's universe and Shariah list, so delisted or demoted stocks are missing (a small upward bias).

Generated 2026-12-16 12:11 MYT.
