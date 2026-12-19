# Ranking backtest: last 250 trading days

Buy setups averaged +0.04R per trade over 2851 picks, better than the rest (-0.02R over 76332). The top 10 averaged +0.04R and beat the average pick (-0.02R).

| Group | Picks | Target hit | Stopped | Timed out | Avg R | Total R |
|---|---:|---:|---:|---:|---:|---:|
| All picks | 79183 | 50% | 35% | 14% | -0.02 | -1580.5 |
| Buy setups | 2851 | 21% | 59% | 19% | +0.04 | +117.1 |
| Not buy setups | 76332 | 51% | 35% | 14% | -0.02 | -1697.6 |
| Rank 1-10 | 2398 | 20% | 60% | 20% | +0.04 | +95.1 |
| Rank 11-25 | 3555 | 28% | 54% | 18% | +0.01 | +36.5 |
| Rank 26-50 | 5941 | 33% | 52% | 15% | -0.03 | -187.1 |
| Rank 51-100 | 11963 | 46% | 44% | 10% | -0.03 | -390.5 |
| Rank 101+ | 55326 | 56% | 30% | 15% | -0.02 | -1134.4 |
| Rank 1-10, buy setups only | 2153 | 20% | 60% | 20% | +0.05 | +100.3 |
| Volume breakouts | 1049 | 16% | 54% | 30% | +0.13 | +136.1 |
| Bursa | 35688 | 47% | 37% | 16% | -0.07 | -2365.5 |
| Bursa buy setups | 1307 | 19% | 56% | 25% | +0.06 | +76.0 |
| US | 43495 | 53% | 34% | 13% | +0.02 | +785.0 |
| US buy setups | 1544 | 23% | 62% | 15% | +0.03 | +41.1 |

0 picks are still within their holding window (10 trading days, 20 for volume breakouts) and are not counted yet.

- Each pick is bought at its pick-date close, with the app's stop (support − 0.5 × ATR) and target (resistance). Exits: the first level hit within 10 trading days, otherwise that day's close.
- Volume breakouts use their own plan: stop 1 × ATR under the broken level, target 3R, exit after 20 trading days.
- A day that touches both levels counts as stopped out; a gap through a level exits at the open.
- R = result ÷ planned risk. Avg R above 0 means the group made money on average.
- Ranks are across Bursa and US stocks together; crypto is ranked on the phone and not included.
- Not investment advice: past results of a rule-based ranking don't predict future ones.
- Backtest: today's universe and Shariah list, so delisted or demoted stocks are missing (a small upward bias).

Generated 2026-12-19 15:41 MYT.
