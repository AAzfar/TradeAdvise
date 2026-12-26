# Ranking backtest: last 250 trading days

Buy setups averaged +0.04R per trade over 2846 picks, better than the rest (-0.02R over 75967). The top 10 averaged +0.04R and beat the average pick (-0.02R).

| Group | Picks | Target hit | Stopped | Timed out | Avg R | Total R |
|---|---:|---:|---:|---:|---:|---:|
| All picks | 78813 | 50% | 35% | 14% | -0.02 | -1328.2 |
| Buy setups | 2846 | 21% | 59% | 19% | +0.04 | +121.7 |
| Not buy setups | 75967 | 51% | 35% | 14% | -0.02 | -1449.9 |
| Rank 1-10 | 2392 | 20% | 60% | 20% | +0.04 | +99.9 |
| Rank 11-25 | 3556 | 28% | 54% | 18% | +0.02 | +70.9 |
| Rank 26-50 | 5935 | 33% | 52% | 15% | -0.03 | -190.6 |
| Rank 51-100 | 11934 | 46% | 44% | 10% | -0.03 | -326.8 |
| Rank 101+ | 54996 | 56% | 30% | 15% | -0.02 | -981.7 |
| Rank 1-10, buy setups only | 2148 | 20% | 60% | 20% | +0.05 | +105.8 |
| Volume breakouts | 1040 | 16% | 54% | 30% | +0.13 | +134.3 |
| Bursa | 35472 | 47% | 37% | 16% | -0.06 | -2162.3 |
| Bursa buy setups | 1296 | 19% | 56% | 24% | +0.05 | +71.3 |
| US | 43341 | 53% | 34% | 13% | +0.02 | +834.1 |
| US buy setups | 1550 | 23% | 62% | 15% | +0.03 | +50.5 |

0 picks are still within their holding window (10 trading days, 20 for volume breakouts) and are not counted yet.

- Each pick is bought at its pick-date close, with the app's stop (support − 0.5 × ATR) and target (resistance). Exits: the first level hit within 10 trading days, otherwise that day's close.
- Volume breakouts use their own plan: stop 1 × ATR under the broken level, target 3R, exit after 20 trading days.
- A day that touches both levels counts as stopped out; a gap through a level exits at the open.
- R = result ÷ planned risk. Avg R above 0 means the group made money on average.
- Ranks are across Bursa and US stocks together; crypto is ranked on the phone and not included.
- Not investment advice: past results of a rule-based ranking don't predict future ones.
- Backtest: today's universe and Shariah list, so delisted or demoted stocks are missing (a small upward bias).

Generated 2026-12-26 16:21 MYT.
