<div align="center">

# 🎬 WhatToWatch

### Intelligent Movie Recommendation and Discovery

_Vector Search · Hybrid Search · Reranking · AI Chatbot_

[Features](#-features) · [Evaluation](#-retrieval-evaluation) · [Architecture](#-architecture) · [Tech Stack](#-tech-stack) · [Data Sources](#-data-sources) · [Getting Started](#-getting-started)

</div>

---

WhatToWatch is a movie discovery web application inspired by Netflix. Users can search for movies in natural language, receive personalized recommendations, and ask a local AI assistant for suggestions. The catalog contains **46,923 movies**.

## ✨ Features

| Feature                          | Description                                                                       |
| -------------------------------- | --------------------------------------------------------------------------------- |
| **Hybrid search**                | BGE-M3 dense and sparse vectors, merged with Reciprocal Rank Fusion; falls back to title matching, and says so, when the AI service is unavailable |
| **Similar movies**               | Nearest neighbours of a movie's dense vector                                       |
| **Personalized recommendations** | Based on the user's ratings (at least three)                                       |
| **Local AI chatbot**             | Qwen2.5 3B on Ollama, answering from retrieved catalogue movies; candidates are re-scored with `bge-reranker-v2-m3` |
| **Discover and library**         | Filters by genre, year, runtime and rating; favorites, lists, ratings and history |
| **Trailers**                     | YouTube trailers embedded from TMDB video metadata                                 |
| **Offline evaluation**           | nDCG@10, MRR, Precision@10 and pool-based Recall@10 for retrieval                   |

Search does not use the reranker: on the test laptop's GPU it raised median latency from 23 ms to 364 ms without a measurable quality gain (see below).

## 📊 Retrieval evaluation

60 queries (30 English, 30 Vietnamese; 59 scored). **Relevance labels were graded by Claude and have not been verified by a person.**

| Configuration            | nDCG@10 | MRR   |
| ------------------------ | ------- | ----- |
| Dense                    | 0.634   | 0.935 |
| Sparse                   | 0.434   | 0.678 |
| Hybrid (RRF)             | 0.609   | 0.918 |
| Hybrid + rerank (top 50) | 0.652   | 0.872 |

The 95% confidence intervals of the nDCG@10 differences between dense, hybrid and hybrid + rerank all include 0, so these three cannot be ranked on this set; only sparse is clearly worse. Method, limitations and how to reproduce: [`eval/RESULTS.md`](eval/RESULTS.md).

## 🏗️ Architecture

```mermaid
flowchart LR
    U[User] --> FE[Frontend<br/>Next.js]
    FE --> BE[Backend<br/>Spring Boot]
    BE --> DB[(MySQL)]
    BE --> AI[AI Service<br/>FastAPI]
    AI --> QD[(Qdrant)]
    AI --> LLM[Ollama<br/>Qwen2.5 3B]
    AI -. movie details .-> BE
```

> [!IMPORTANT]
> The backend owns authentication, business rules and account data. The AI service does retrieval, ranking and chat generation; it never reads MySQL directly.

## 🧰 Tech Stack

| Layer           | Technology                                  |
| --------------- | ------------------------------------------- |
| Frontend        | Next.js, React, TypeScript                  |
| Backend         | Java Spring Boot                            |
| Database        | MySQL 8                                     |
| Vector database | Qdrant                                      |
| AI service      | Python, FastAPI, BGE-M3, bge-reranker-v2-m3 |
| Local LLM       | Qwen2.5 3B via Ollama                             |
| Data sources    | IMDb, TMDB                       |
| Deployment      | Docker Compose                              |

## 📚 Data Sources

| Source                                                                              | Used for                                                   |
| ----------------------------------------------------------------------------------- | ---------------------------------------------------------- |
| [IMDb Non-Commercial Datasets](https://developer.imdb.com/non-commercial-datasets/) | Movie catalog: titles, genres, ratings, and crew           |
| [TMDB API](https://www.themoviedb.org/documentation/api)                            | Posters, overviews, keywords, cast, and trailers           |

MovieLens is planned for a later evaluation and is not used yet.

The catalog is in the repository: `data/mysql/movies_data.sql` (movies) and `backend/src/main/resources/seed/` (genres, top cast and directors, loaded by the backend on first start). The movie vectors are **not** in Git: they come from a 357 MB Qdrant snapshot that the team shares separately.

> This product uses the TMDB API but is not endorsed or certified by TMDB. IMDb data is used for non-commercial, educational purposes only.

## 🚀 Getting Started

**Requirements:** Docker with Compose.

**1. Clone the repository**

```bash
git clone https://github.com/Khanhlc2005/WhatToWatch.git
cd WhatToWatch
```

**2. Create the environment file with random secrets**

```bash
tools/setup_env.sh
```

It copies `.env.example` to `.env` if needed and only fills in secrets that are missing. The application does not start without them.

> [!IMPORTANT]
> If you already have a MySQL volume from an earlier version (root password `root`), run `tools/upgrade_mysql_volume.sh` once. It keeps the data. Everyone has to sign in again, because the signing key changed.

**3. Start the core services**

```bash
docker compose up -d --build mysql backend frontend
```

The first start also loads cast and directors (about 450,000 rows), which takes a little while.

**4. Open the application**

| Service     | URL                                          |
| ----------- | -------------------------------------------- |
| Web app     | <http://localhost:3000/browse>               |
| Backend API | <http://localhost:8080/movie-recommendation> |

All ports listen on `127.0.0.1` only. These three services are enough for browsing, filtering, title search and accounts.

### Semantic search, recommendations and chat

`POST /chat/stream` answers like `POST /chat` but as server-sent events: `stage` events (`understanding`, `searching`, `reading`, `writing`), then one `result` or `error` event. The model's tokens are not streamed, because a reply is only shown after it has been checked against the catalogue.

1. Get `movies-46923-2026-10-11.snapshot` from the team, then restore it (needs Python 3; an existing collection is not overwritten):

   ```bash
   docker compose up -d qdrant
   python3 tools/restore_qdrant.py path/to/movies-46923-2026-10-11.snapshot
   ```

2. For chat, install [Ollama](https://ollama.com) on the host and run `ollama pull qwen2.5:3b`. On Linux, Ollama only listens on the host loopback: set `OLLAMA_BASE_URL=http://host.docker.internal:11435` in `.env` and add `--profile ai-local` to the command below to start the bundled proxy.

3. Start all services:

   ```bash
   docker compose up -d --build
   ```

The AI service downloads BGE-M3 and the reranker on first use. To run offline from a local cache instead, set `HF_HUB_OFFLINE=1`, `EMBEDDING_MODEL_PATH` and `RERANKER_MODEL_PATH` to the snapshot folders.

> [!WARNING]
> Do not run `docker compose down -v` without a backup. It deletes the data volumes.

## 📁 Project Structure

```text
├── ai-service/   FastAPI service for embeddings and reranking
├── backend/      Spring Boot API and business logic
├── frontend/     Next.js web application
├── qdrant/       Qdrant configuration and schema
├── data/         Database dump, pipeline scripts and their tests
├── eval/         Retrieval evaluation: queries, labels, scripts and results
├── tools/        Setup, restore and seed scripts
└── docs/         Project documentation
```
