# Relevance rubric (fixed; judges must use only this)

You see: a search query and one candidate movie (title, genres, overview, cast/director). You do NOT know which
search system returned it. Judge only the match between the query's *intent* and the movie, using the given fields.
Do not use outside popularity, rating, or whether you "like" the movie. If you recognise the movie, you may use
well-known facts about it only to confirm the given fields, never to rescue a mismatch.

## Grades
- **2 = highly relevant**: the movie clearly satisfies the main intent of the query. All key constraints are met
  (genre, mood, plot element, named person, language/era if stated). A user would be happy to get it.
- **1 = partially relevant**: it satisfies part of the intent (e.g. right genre but not the plot, right mood but
  wrong setting, actor appears only in a minor role, same theme but weak). A user might accept it.
- **0 = not relevant**: it does not satisfy the main intent, or only shares surface words/title tokens.

## Rules
- A stated hard constraint that is violated (wrong named actor/director, wrong genre, "not X") -> grade 0 or at most 1.
- Vague queries (e.g. "something cozy for a rainy day"): grade 2 only if mood/genre/overview clearly fit.
- Query in Vietnamese: judge meaning, not language of the overview.
- Empty/very short overview: judge using genres and title; do not guess plot -> usually 0 or 1.
- Be consistent: same evidence -> same grade across the batch.

## Examples
| Query | Movie | Grade | Why |
|---|---|---|---|
| space crew travels through a wormhole | Interstellar (crew goes through wormhole to find new planet) | 2 | exact plot |
| space crew travels through a wormhole | Gravity (astronaut stranded in orbit) | 1 | space survival, no wormhole/crew voyage |
| space crew travels through a wormhole | A rom-com set in Paris | 0 | no overlap |
| movies directed by Christopher Nolan | Inception (dir. Christopher Nolan) | 2 | named director matches |
| movies directed by Christopher Nolan | Interstellar-like film by another director | 0 | director constraint violated |
| phim kinh dị ma ám ngôi nhà | haunted-house horror | 2 | genre + theme |
| phim kinh dị ma ám ngôi nhà | horror about a serial killer, no haunting | 1 | genre only |
| funny movie about friends | war drama | 0 | genre/mood mismatch |

## Output format (one JSON object per line)
`{"id": "<item id>", "grade": 0|1|2, "reason": "<one short sentence>"}`
