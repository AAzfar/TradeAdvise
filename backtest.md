# Ranking backtest: last 250 trading days

Buy setups averaged -0.00R per trade over 1923 picks, better than the rest (-0.02R over 77337). The top 10 averaged +0.01R and beat the average pick (-0.02R).

| Group | Picks | Target hit | Stopped | Timed out | Avg R | Total R |
|---|---:|---:|---:|---:|---:|---:|
| All picks | 79260 | 51% | 35% | 14% | -0.02 | -1631.7 |
| Buy setups | 1923 | 25% | 62% | 13% | -0.00 | -5.4 |
| Not buy setups | 77337 | 52% | 35% | 14% | -0.02 | -1626.3 |
| Rank 1-10 | 2385 | 24% | 61% | 15% | +0.01 | +14.5 |
| Rank 11-25 | 3548 | 31% | 53% | 17% | +0.01 | +28.1 |
| Rank 26-50 | 5944 | 33% | 53% | 15% | -0.05 | -275.6 |
| Rank 51-100 | 11925 | 47% | 43% | 10% | -0.03 | -327.0 |
| Rank 101+ | 55458 | 56% | 30% | 14% | -0.02 | -1071.7 |
| Rank 1-10, buy setups only | 1792 | 25% | 62% | 13% | +0.01 | +15.2 |
| Bursa | 35953 | 47% | 37% | 16% | -0.07 | -2431.6 |
| Bursa buy setups | 757 | 22% | 59% | 19% | -0.01 | -9.8 |
| US | 43307 | 54% | 34% | 12% | +0.02 | +799.9 |
| US buy setups | 1166 | 27% | 64% | 9% | +0.00 | +4.4 |

43 picks are still within their 10-day window and are not counted yet.

- Each pick is bought at its pick-date close, with the app's stop (support − 0.5 × ATR) and target (resistance). Exits: the first level hit within 10 trading days, otherwise that day's close.
- A day that touches both levels counts as stopped out; a gap through a level exits at the open.
- R = result ÷ planned risk. Avg R above 0 means the group made money on average.
- Ranks are across Bursa and US stocks together; crypto is ranked on the phone and not included.
- Not investment advice: past results of a rule-based ranking don't predict future ones.
- Backtest: today's universe and Shariah list, so delisted or demoted stocks are missing (a small upward bias).

Generated 2026-12-16 12:46 MYT.
