# A1ex Engineering Rules & Team Roster

## Team Roles
| Role | Identifier | Responsibilities |
| --- | --- | --- |
| Chief Commander, Product Architect & Frontend Lead | `Gemini-Neon-High \| 指挥官&前端` | System architecture, milestone planning, API contract ownership, full Frontend UI/UX & visual polish, cross-layer review, Git/CI coordination, course documentation. |
| Backend Tech Lead & Java Engineer | `GPT-6.3-Astra-High \| 后端总监` | All Java backend modules (`a1ex-*`), LangChain4j integration, SQLite persistence, RAG/Memory/Tools/MCP/Scheduler implementation, JUnit 5 unit & integration tests, Maven packaging. |

## Core Engineering Standards
1. **Java First**: Backend must be clean, idiomatic **Java 21** (records, sealed interfaces, pattern matching, Virtual Threads, structured concurrency where helpful) built on **Spring Boot 3.5** and **LangChain4j**.
2. **Strict Module Boundaries**:
   - `a1ex-common` has ZERO Spring/Web dependencies.
   - `a1ex-storage`, `a1ex-llm`, `a1ex-rag`, `a1ex-memory`, `a1ex-tools`, `a1ex-agent` keep clean interfaces and constructors (easy to unit-test without booting full web context).
   - `a1ex-server` wires everything via Spring Boot configuration and exposes strictly the endpoints defined in `docs/API_CONTRACT.md`.
3. **Safety & Reliability**:
   - Canonicalize all workspace file paths (`toAbsolutePath().normalize()` + symlink check) to prevent path traversal.
   - Protect outbound web fetches against SSRF (block loopback, link-local, RFC1918 private networks except explicit local Ollama / MCP endpoints).
   - Never log raw API keys, SMTP passwords, or decrypted secrets; mask secrets in all API responses (`sk-****1234`).
   - Encrypt persisted API keys and SMTP credentials locally using AES-256-GCM.
   - Global exception handler returns consistent `ApiError` JSON payloads—never raw stack traces or unhandled crashes.
4. **Testing Discipline**:
   - Every backend module must include thorough JUnit 5 unit tests (`*Test.java`) and `a1ex-server` must include MockMvc / SpringBootTest integration tests.
   - All tests must run deterministically offline in CI (use mock/stub `ChatModel` & temp SQLite directories; never require live API keys in tests).
5. **Incremental Git Commits**:
   - Commit cleanly at the end of every milestone with conventional commit messages (`feat:`, `fix:`, `test:`, `docs:`, `ci:`).
   - Verify `mvnw test` / `mvnw verify` and frontend `npm run build` pass before pushing.
