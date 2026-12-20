Testing now includes CA-261220-4WLQTN, which independently refreshes Product knowledge, Lessons and reviews from disk every hour by default, with configurable intervals. This ticket explicitly prohibits periodic knowledge filesystem scans. Which behavior should govern the merged cache?

1. **Keep configurable periodic refreshes.** Preserve testing's settings and external-edit detection, accepting periodic filesystem scans.
2. **Use event-driven refresh only.** Preserve this ticket's zero-scan requirement, removing or revising the conflicting settings and maintenance tests.

I recommend option 2 for the stated performance goals. It requires coordinated changes outside the seven conflicted files. Which option should take precedence?