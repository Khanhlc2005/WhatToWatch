# Kế hoạch xử lý vấn đề WhatToWatch

Kiểm tra lại ngày 22/12/2026 tại `75a67d9`. Thực hiện cùng ngày trên nhánh `fix/ke-hoach-van-de`, đã commit, chưa push.

Cỡ việc: S = một PR nhỏ; M = một PR nhiều file kèm test; L = nhiều PR.
Viết tắt: `BE` = `backend/src/main/java/com/project/movie_recommendation`, `AI` = `ai-service/app`, `FE` = `frontend`.

## 1. Bảng tổng hợp

"Trạng thái" là kết quả kiểm tra vấn đề trên code cũ.

| Mã | Vấn đề | Trạng thái | Mức | Cỡ | Phụ thuộc | Thực hiện | Quyết định của tôi |
|---|---|---|---|---|---|---|---|
| V01 | Search trang 2 lặp trang 1 | Xác nhận | P0 | S | | Xong | |
| V02 | MySQL không có diễn viên, đạo diễn | Xác nhận | P0 | M | | Xong | |
| V03 | Clone mới không dựng lại được Qdrant | Xác nhận | P1 | M | file snapshot | Xong | |
| V04 | README nói khác code | Đúng một phần | P1 | S | V03, V13, V18 | Xong | |
| V05 | Secret trong repo, cổng mở mọi interface | Xác nhận | P0 | S | | Code xong, máy bạn cần nâng cấp | |
| V06 | Giữ transaction trong lúc chờ LLM | Xác nhận | P1 | M | | Xong | |
| V07 | Hàng đợi sở thích nằm trong RAM | Xác nhận | P1 | S | V06 | Xong | |
| V08 | Schema tự sinh, không có migration | Xác nhận | P2 | M | V02 | Để sau bảo vệ | |
| V09 | Next 11, React 17, TypeScript 4.3 | Xác nhận | P2 | L | V17 | Để sau bảo vệ | |
| V10 | Phim adult không bị lọc | Xác nhận | P0 | S | | Xong | |
| V11 | "Phim tương tự" không dùng vector | Xác nhận | P1 | M | V10, V03 | Xong, chất lượng chưa đều | |
| V12 | Ô tìm kiếm ghi "Movie title" | Xác nhận | P1 | S | V01 | Xong | |
| V13 | Query đánh giá chưa gán nhãn | Đúng một phần | P1 | S | V16 | Xong phần tài liệu | |
| V14 (mới) | Browse/Discover hiện phim cổ nhất trước | Xác nhận | P0 | S | | Xong | |
| V15 (mới) | Fallback của Search khó tới người dùng | Xác nhận | P1 | S | V01 | Code xong, xem lưu ý `.env` | |
| V16 (mới) | Kết quả đánh giá chỉ nằm trên một máy | Xác nhận | P0 | S | | Đã commit, chưa push | |
| V17 (mới) | CI và dependency chưa đủ chắc | Xác nhận | P1 | M | | Xong, CI chưa chạy trên GitHub | |
| V18 (mới) | Lệnh chạy tối thiểu vẫn kéo AI service | Xác nhận | P1 | S | | Xong | |
| V19 (mới) | Next.js tự gọi TMDB và YouTube | Xác nhận | P2 | M | | Để sau bảo vệ | |
| V20 (mới) | Sai đường dẫn hoặc method trả 500 | Xác nhận | P2 | S | | Chưa làm | |
| V21 (mới) | AI chạy offline không nạp được BGE-M3 nếu thiếu đường dẫn model | Xác nhận | P2 | S | | Chỉ ghi vào README | |
| V22 (mới) | Phim tương tự bị kéo theo từ trùng trong tên | Xác nhận | P2 | M | V11 | Chưa làm | |
| V23 (mới) | Chat không hiểu "phim đầu tiên" / "the first one" | Xác nhận | P1 | S | | Xong | |

## 2. Chi tiết

### V01. Search trang 2 lặp trang 1
- **Bằng chứng cũ:** `FE/pages/search.tsx` và `FE/pages/api/movies/search.ts` đếm từ 0; backend đếm từ 1.
- **Đã làm:** frontend đếm từ 1; backend từ chối `page<1`.
- **Kiểm chứng:** ba trang 60 ID không trùng; `page=0` trả 400.

### V02. MySQL không có diễn viên, đạo diễn
- **Bằng chứng cũ:** `movie_cast`, `movie_crew`, `people` đều 0 dòng; dump chỉ tạo `movies`.
- **Đã làm:** `tools/seed_credits.py` tạo `resources/seed/credits.tsv.gz` (9,5 MB, đạo diễn và 10 diễn viên đầu); `CreditSeeder` nạp khi hai bảng rỗng.
- **Kiểm chứng:** DB mới nạp 447.346 cast và 50.695 đạo diễn trong 12 giây; Interstellar có cast và Christopher Nolan; không trùng cặp phim–đạo diễn.
- **Còn lại:** `movie_keywords` vẫn rỗng (ngoài phạm vi). Câu hỏi chat theo đạo diễn chưa thử với LLM thật (DB đang chạy chưa nạp diễn viên, đạo diễn). Cần Khánh Vũ review.

### V03. Clone mới không dựng lại được Qdrant
- **Đã làm:** `tools/restore_qdrant.py` (kiểm SHA-256, không ghi đè, tạo `user_profiles`); README; hai script `run_catalog_*.sh` nhận `HF_CACHE_DIR`.
- **Kiểm chứng:** restore trên volume mới được 46.923 point; chạy lại không ghi đè; search trả hybrid.
- **Giới hạn:** chỉ clone repo vẫn chưa đủ, phải có file snapshot. Hai script index mới sửa, chưa chạy.

### V04. README nói khác code
- **Đã làm:** sửa Features, sơ đồ, nguồn dữ liệu, hướng dẫn chạy, cấu trúc thư mục; thêm mục kết quả đánh giá.

### V05. Secret trong repo, cổng mở mọi interface
- **Đã làm:** JWT key và mật khẩu lấy từ `.env` (thiếu thì không khởi động; key dưới 64 ký tự bị từ chối); user MySQL riêng `whattowatch`; 3306 và 8080 chỉ nghe `127.0.0.1`; `tools/setup_env.sh`, `tools/upgrade_mysql_volume.sh`; CI Compose dùng giá trị giả.
- **Kiểm chứng:** token ký bằng key cũ bị 401; trên bản sao volume kiểu cũ, dữ liệu còn nguyên và mật khẩu `root` cũ bị từ chối; cổng map ra `127.0.0.1`.
- **Còn lại:** container và `.env` trên máy bạn **chưa** đổi. Key cũ vẫn nằm trong lịch sử Git nên không được dùng lại.

### V06. Giữ transaction trong lúc chờ LLM
- **Đã làm:** `ConversationService` ghi tin người dùng trong transaction ngắn, gọi AI bên ngoài, ghi trả lời trong transaction thứ hai; AI lỗi thì trả `conversationId` để gửi lại không trùng; `RecommendationService` bỏ transaction; tắt `open-in-view`; thêm transaction đọc cho ratings và watch history.
- **Kiểm chứng:** AI giả treo, 15 chat cùng chờ 60 giây, `/movies/{id}` trả tối đa 64 ms; tin nhắn còn; gửi lại chỉ có một cặp user/assistant; các endpoint cá nhân trả 200.

### V07. Hàng đợi sở thích nằm trong RAM
- **Đã làm:** khi khởi động xếp lại mọi user có từ 3 rating; AI trả `cold_start` cho user đủ rating thì xếp lại.
- **Kiểm chứng:** restart backend, đủ 3/3 user được gửi lại (AI giả ghi nhận). Chưa thử xóa profile thật trong Qdrant.

### V08. Schema tự sinh, không có migration
- **Đề xuất (chưa làm):** Flyway với baseline từ schema hiện tại rồi chuyển `validate`; sao lưu DB trước. Còn bảng `user_preferences` rỗng không có entity.

### V09. Next 11, React 17, TypeScript 4.3
- **Đề xuất (chưa làm):** không nâng trước bảo vệ; sau đó nâng từng bậc.

### V10. Phim adult không bị lọc
- **Đã làm:** loại `adult` ở mọi truy vấn MySQL, khi hydrate kết quả AI, ở trang chi tiết và trailer, và trong filter Qdrant.
- **Kiểm chứng:** 16 ID adult không xuất hiện khi tìm bằng chính tên của chúng; chi tiết trả "Movie not found". Dữ liệu không bị xóa.

### V11. "Phim tương tự" không dùng vector
- **Đã làm:** `GET /movies/{id}/similar` (AI: `/internal/qdrant/similar/{id}`); modal hiện "More like this", AI tắt thì về danh sách cùng ngôn ngữ như cũ.
- **Kiểm chứng:** 10 phim mẫu đều không chứa chính nó hay phim adult. Interstellar, The Godfather, Toy Story, The Dark Knight tốt; xem V22.
- **Còn lại:** chưa xem giao diện trên trình duyệt.

### V12. Ô tìm kiếm ghi "Movie title"
- **Đã làm:** đổi nhãn, placeholder và hai câu hướng dẫn sang "tên hoặc mô tả".

### V13. Query đánh giá chưa gán nhãn
- **Đã làm:** README và `data/evaluation/README.md` ghi nguồn nhãn (Claude), giới hạn, khoảng tin cậy.
- **Còn lại:** không chấm tay (theo quyết định); báo cáo đồ án cần ghi cùng nội dung.

### V14. Browse/Discover hiện phim cổ nhất trước
- **Đã làm:** sắp xếp mặc định `(v*R + m*C)/(v+m)` với `m = 25000`, `C = 6,25` trong `application.yaml`; dùng cho filter và các hàng thể loại ở home; client gửi `sort` thì giữ nguyên.
- **Kiểm chứng:** Discover mở đầu bằng Shawshank, Godfather; Comedy là Forrest Gump, Pulp Fiction; lọc hai thể loại đếm khớp SQL.
- **Lưu ý:** `m` là giá trị tôi chọn, nên xem lại. Home-feed đo được khoảng 1,4 giây (bản đang chạy 0,7–2,0 giây).

### V15. Fallback của Search khó tới người dùng
- **Đã làm:** timeout AI cho search mặc định 30 giây; response có `searchMode`; giao diện báo khi chỉ tìm theo tên.
- **Kiểm chứng:** AI treo thì sau 30 giây trả `title`.
- **Lưu ý:** `.env` trên máy bạn đang đặt `AI_SERVICE_SEARCH_TIMEOUT_SECONDS=120`, ghi đè giá trị mới. Cần đổi thành 30.

### V16. Kết quả đánh giá chỉ nằm trên một máy
- **Đã làm:** bỏ ignore cho `eval/PLAN.md`; thêm cách tính lại vào `eval/RESULTS.md`. Không có secret trong `eval/`.
- **Kiểm chứng:** `compute_ndcg.py` trên bản sao cho ra các file giống hệt.
- **Còn lại:** phải push thì mới được bảo toàn ngoài máy này.

### V17. CI và dependency chưa đủ chắc
- **Đã làm:** ghim `requirements.txt` và torch theo image đang chạy; CI chạy thêm `data/tests`; backend CI có MySQL và bật test khởi động.
- **Kiểm chứng:** backend 34/34, AI 236, data 58 test qua; các phiên bản ghim khớp image hiện có.
- **Còn lại:** **chưa build lại được image AI** (ổ `/` đầy giữa chừng); workflow chưa chạy trên GitHub; `ruff` chưa chạy.

### V18. Lệnh chạy tối thiểu vẫn kéo AI service
- **Đã làm:** bỏ `depends_on: ai-service` của backend.
- **Kiểm chứng:** dry-run chỉ tạo `mysql`, `backend`, `frontend`.

### V19. Next.js tự gọi TMDB và YouTube
- **Đề xuất (chưa làm):** bỏ `FE/lib/trailerLookup.ts` và chỉ dùng trailer trong DB, hoặc chuyển sang Spring Boot.

### V20. Sai đường dẫn hoặc method trả 500
- **Bằng chứng:** `GET /ratings` trả 500; `GlobalExceptionHandler` bắt mọi `Exception`.
- **Sửa:** trả 404/405 cho hai trường hợp này. **Xong khi:** có test cho cả hai.

### V21. AI offline không nạp được BGE-M3
- **Bằng chứng:** `HF_HUB_OFFLINE=1` mà không đặt `EMBEDDING_MODEL_PATH` thì warmup lỗi `IncompleteSnapshotError` (cache thiếu file ONNX không dùng tới).
- **Sửa:** tự tìm snapshot trong cache, hoặc giữ hướng dẫn đặt đường dẫn.

### V22. Phim tương tự bị kéo theo tên
- **Bằng chứng:** Se7en ra "Furious 7", "The Seven-Ups"; Get Out ra "The Get Out", "Age Out"; La La Land ra "Going Down in La-La Land".
- **Nguyên nhân khả dĩ:** dense vector được tạo từ văn bản có cả tên phim (chưa kiểm chứng). Có thể lọc thêm theo thể loại.

### V23. Chat không hiểu "phim đầu tiên" / "the first one"
- **Bằng chứng cũ:** `_follow_up_movie_ids` chỉ nhận "phim đó", "the movie", "this film"... Sau khi gợi ý "Space Raiders", hỏi "Tell me more about the first one" thì trả phim "First Time".
- **Đã làm:** nhận thứ tự (đầu tiên đến thứ ba, cuối cùng; first đến third, last) và chỉ đưa đúng phim đó cho model. Cần Nam Anh review.
- **Kiểm chứng:** test cho các cách hỏi; thử lại với Qwen2.5 3B trả đúng "Space Raiders".

## 3. Thứ tự đã làm
V16 → V14 + V10 → V01 + V15 → V06 + V07 → V12 → V02 → V11 → V05 + V18 → V17 → V03 → V13 + V04.

Đề xuất commit theo từng nhóm trên. Sau bảo vệ: V08, V09, V19; V20–V22 tùy thời gian.

## 4. Quyết định đã chốt
1. Không phát hành snapshot qua GitHub Release; nhóm tự chuyển file.
2. Phim adult: ẩn, không xóa.
3. AI lỗi: giữ tin nhắn và cho gửi lại.
4. Không chấm tay 357 mẫu; báo cáo ghi rõ nhãn do Claude chấm.
5. Search vẫn tắt rerank.
6. V02, V05, V06 do Khánh Bùi làm.

## 5. Bổ sung sau


### V24. Browse chưa cá nhân hóa và lặp phim giữa các hàng
- **Bằng chứng cũ:** chỉ hàng "For you" (10 phim) theo gu; banner ngẫu nhiên trong top 10; không lọc trùng; frontend không dùng `GET /movies/home-feed`.
- **Đã làm (nhánh `feat/browse-rows`, chưa push):** `HomeFeedService` trả `{status, hero, rows}`; thêm hàng "Because you liked" (tối đa 3) và "New for your taste"; lọc trùng ở backend; bỏ "Critically Acclaimed"; timeout AI riêng 5 giây (`AI_SERVICE_HOME_TIMEOUT_SECONDS`); Browse gọi một lần.
- **Kiểm chứng (23/12/2026, MySQL mới và bản sao Qdrant, tài khoản test):** backend 44 test cộng `contextLoads`, frontend tsc/contract/lint/build đạt; hai tài khoản khác gu cho hàng khác nhau, không trùng ngoài Top 10; tắt hoặc treo AI vẫn còn hàng chung (khoảng 5,07 giây). Thời gian đã ổn định, trước → sau: khách 715 → 48 ms, đã đăng nhập 735 → 375 ms.
- **Sửa kèm:** đóng modal bằng Escape trước đây giữ URL `/movies/{id}`; nay về lại trang cũ như nút ✕.
- **Cách hiểu đã chọn:** một lời gọi AI lỗi thì bỏ các lời gọi sau, `unavailable` chỉ khi lời gọi gợi ý đầu tiên lỗi; phim trên banner không lặp ở hàng dưới; phim gốc xếp theo ngày chấm lần đầu (`ratings` không có `updated_at`).
- **Còn lại:** hàng "Because you liked" vẫn bị kéo theo tên (V22): La La Land ra "Going Down in La-La Land", Up ra "Up Periscope". Lọc chung một thể loại không đủ. Khi AI chết, mỗi lần tải trang của người đã chấm sao vẫn chờ 5 giây. Cần Khánh Vũ review phần Spring Boot.

### V25. Browse đợt 2: thêm hàng cá nhân hóa, "See all", chấm sao nhanh
- **Đã làm (nhánh `feat/browse-rows`, chưa push):** hàng `watch_later`, `favorite_genre` (từ 2 phim, trung bình ≥ 3,5), `hidden_gems` (IMDb ≥ 7,0, dưới 25.000 vote), `outside_usual`; tối đa 5 hàng cá nhân hóa theo thứ tự ưu tiên, hàng khám phá xoay vòng theo ngày; "See all" sang Discover hoặc trang `/for-you` (100 phim); chấm sao trên thẻ ở Browse và `/for-you`.
- **Kiểm chứng (23/12/2026, MySQL mới và bản sao Qdrant, tài khoản test):** backend 53 test cộng `contextLoads`; frontend tsc/contract/lint/build đạt; 19 tên thể loại khớp payload Qdrant; đọc home-feed không tạo watchlist; tắt hoặc treo AI vẫn còn `watch_later` và `outside_usual`. Thời gian đã đăng nhập 370 → 300 ms, đo vào ngày `outside_usual` (hàng khám phá không gọi AI); ngày `new_for_you` hoặc `hidden_gems` có thêm một lời gọi nên sẽ chậm hơn. Khách khoảng 50 ms.
- **Còn lại:** đánh giá 3 sao có trọng số 0 trong profile (`preference.py`), nên user có đủ rating nhưng dưới 3 cái khác 3 sao không bao giờ có profile. Trọng số này có từ trước; thông báo "We are preparing… Check back in a moment" là mới ở nhánh này và với họ sẽ không bao giờ hết. User chỉ chấm thấp nhận gợi ý lạ. Nút Favourite/Watch later vẫn gọi 2 request trạng thái mỗi thẻ (`/for-you` khoảng 200). `WatchlistService` có thể lỗi khi user có từ 2 list mà không có "Default Watchlist" (đọc code, chưa chạy thử). Cần Khánh Vũ review.
