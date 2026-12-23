# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

- **Chính:** người xem phổ thông chưa biết tối nay xem gì, muốn tìm và chọn được một phim nhanh.
- **Phụ:** giảng viên/hội đồng đánh giá đồ án, cần thấy rõ search, recommendation, chatbot và lý do đề xuất khi demo.
- Khi hai nhu cầu xung đột, ưu tiên người xem. Năng lực AI lộ ra qua chính việc chọn phim, không qua màn trình diễn riêng.

## Product Purpose

Website khám phá và đề xuất phim (đồ án Major Project của nhóm ba người). Người dùng tìm phim bằng tên hoặc bằng mô tả nội dung, tâm trạng, con người; nhận đề xuất theo rating của mình; hỏi trợ lý chat; xem trailer và nơi xem phim; lưu phim lại. Thành công là người dùng đi từ "chưa biết xem gì" tới một phim họ muốn xem.

## Positioning

Search, đề xuất có lý do và chatbot là **một trải nghiệm chung** cho một việc: chọn được phim. Chatbot chạy local và trả lời từ phim có thật trong catalog.

## Operating Context

- Luồng chính: Landing → Browse (hero, For you, Top rated, New releases) → Search / Discover / Chatbot W2W → chi tiết phim → rating, Favourite, Watch later, My lists.
- Đường dẫn khác: `/for-you`, `/library/*`, `/me/ratings`, `/me/history`.
- Guest được browse, search, lọc, xem chi tiết và trailer. Dữ liệu và thao tác cá nhân yêu cầu đăng nhập.
- Frontend gọi Spring Boot qua API route của Next.js; Spring Boot gọi AI service.
- Demo chạy local (Docker Compose, Ollama, GPU laptop).

## Capabilities and Constraints

- Catalog 46.923 phim, nguồn IMDb + TMDB.
- Hybrid search (BGE-M3 dense + sparse, RRF). Khi AI service không trả lời, chuyển sang tìm theo tên và **nói rõ cho người dùng**.
- Đề xuất cá nhân cần ít nhất 3 rating (thang 1–5, khác thang IMDb).
- Chatbot dùng Qwen2.5 3B qua Ollama. Thiếu dữ liệu thì nói rõ, không bịa phim, metadata hay lý do đề xuất.
- Trailer là YouTube embed; thiếu thì fallback. Nơi xem hiển thị theo nhóm Stream / Rent / Buy.
- Không lưu trữ hoặc phát full movie.
- Stack: Next.js 11 (pages router), React 17, SCSS modules.
- Tuân thủ điều kiện sử dụng và attribution của IMDb Non-Commercial Datasets và TMDB.

## Brand Commitments

- Tên: **WhatToWatch**. Logo: ticket mark đi cùng wordmark.
- Giao diện tiếng Anh, dark only, desktop-first.
- Giọng ngắn gọn, ấm áp, xưng "you". Trợ lý tự gọi là WhatToWatch, không gọi là "AI" hay "bot". Lỗi nói rõ chuyện gì xảy ra và nên làm gì tiếp. Không emoji.
- Thuật ngữ UI: "Chatbot W2W", "Watch later", "Favourite", "My lists".
- Thiết kế hiện hành (ràng buộc): `docs/design/whattowatch-design/project/` và `frontend/styles/_tokens.scss`. Bảng trạng thái trong tài liệu đó ghim ở commit cũ; kiểm tra code trước khi tin.

## Evidence on Hand

- Catalog 46.923 phim; poster, backdrop, trailer từ metadata thật.
- `eval/RESULTS.md`: 60 query (30 EN, 30 VI; 59 được chấm). Nhãn do Claude chấm, **chưa có người kiểm chứng**. Dense, hybrid và hybrid + rerank không phân biệt được về mặt thống kê; không được nói cái nào tốt hơn. Reranker không dùng cho search vì tăng độ trễ.
- Chưa có testimonial, số liệu người dùng hay nghiên cứu người dùng. Không được tự tạo.

## Product Principles

1. Mọi màn hình giúp người xem tiến gần hơn tới một lựa chọn.
2. Search, đề xuất và chat dùng chung cách trình bày phim và thao tác, để cảm giác là một sản phẩm.
3. Đề xuất đi kèm lý do có căn cứ.
4. Trung thực về trạng thái: fallback, cold start, thiếu dữ liệu và lỗi được nói rõ.
5. Người xem trước, demo sau.

## Accessibility & Inclusion

Mục tiêu WCAG 2.1 AA (chưa kiểm chứng): contrast AA, dùng được bằng bàn phím, focus thấy rõ, tôn trọng `prefers-reduced-motion`, không truyền đạt trạng thái chỉ bằng màu.
