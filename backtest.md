# Ranking backtest: last 250 trading days

Buy setups averaged +0.05R per trade over 2904 picks, better than the rest (-0.02R over 76175). The top 10 averaged +0.06R and beat the average pick (-0.01R).

| Group | Picks | Target hit | Stopped | Timed out | Avg R | Total R |
|---|---:|---:|---:|---:|---:|---:|
| All picks | 79079 | 50% | 35% | 14% | -0.01 | -1132.6 |
| Buy setups | 2904 | 22% | 59% | 19% | +0.05 | +144.1 |
| Not buy setups | 76175 | 52% | 34% | 14% | -0.02 | -1276.6 |
| Rank 1-10 | 2394 | 20% | 59% | 21% | +0.06 | +132.6 |
| Rank 11-25 | 3554 | 27% | 55% | 18% | +0.01 | +50.8 |
| Rank 26-50 | 5938 | 33% | 52% | 15% | -0.03 | -159.6 |
| Rank 51-100 | 11938 | 46% | 43% | 10% | -0.02 | -282.4 |
| Rank 101+ | 55255 | 56% | 30% | 14% | -0.02 | -873.9 |
| Rank 1-10, buy setups only | 2164 | 20% | 59% | 21% | +0.05 | +113.4 |
| Volume breakouts | 1077 | 16% | 54% | 30% | +0.14 | +151.5 |
| Bursa | 35717 | 47% | 37% | 16% | -0.05 | -1938.9 |
| Bursa buy setups | 1351 | 19% | 56% | 25% | +0.06 | +85.1 |
| US | 43362 | 53% | 34% | 13% | +0.02 | +806.3 |
| US buy setups | 1553 | 24% | 62% | 14% | +0.04 | +59.0 |

0 picks are still within their holding window (10 trading days, 20 for volume breakouts) and are not counted yet.

- Each pick is bought at its pick-date close, with the app's stop (support − 0.5 × ATR) and target (resistance). Exits: the first level hit within 10 trading days, otherwise that day's close.
- Volume breakouts use their own plan: stop 1 × ATR under the broken level, target 3R, exit after 20 trading days.
- A day that touches both levels counts as stopped out; a gap through a level exits at the open.
- R = result ÷ planned risk. Avg R above 0 means the group made money on average.
- Ranks are across Bursa and US stocks together; crypto is ranked on the phone and not included.
- Not investment advice: past results of a rule-based ranking don't predict future ones.
- Backtest: today's universe and Shariah list, so delisted or demoted stocks are missing (a small upward bias).

Generated 2027-01-02 16:58 MYT.
