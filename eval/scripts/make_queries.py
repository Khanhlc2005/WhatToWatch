import json, pathlib
Q = {
"genre": [
 ("en","best horror movies"),("en","classic film noir detective movies"),("en","animated family movies for kids"),
 ("en","epic fantasy adventure films"),("en","romantic comedy"),
 ("vi","phim kinh dị hay nhất"),("vi","phim hành động võ thuật"),("vi","phim hoạt hình dành cho trẻ em"),
 ("vi","phim khoa học viễn tưởng"),("vi","phim tình cảm lãng mạn"),
],
"mood": [
 ("en","feel-good movie that makes you smile"),("en","dark and disturbing psychological thriller"),
 ("en","tearjerker that will make me cry"),("en","relaxing cozy movie for a rainy day"),("en","tense edge-of-your-seat suspense"),
 ("vi","phim vui nhộn giúp thư giãn sau giờ làm"),("vi","phim buồn khiến người xem khóc"),
 ("vi","phim u ám, ám ảnh, căng thẳng"),("vi","phim ấm áp về tình cảm gia đình"),("vi","phim truyền cảm hứng vượt qua khó khăn"),
],
"plot": [
 ("en","a space crew travels through a wormhole to find a new home for humanity"),
 ("en","a man wakes up every day to relive the same day over and over"),
 ("en","group of friends trapped in a remote cabin in the woods with a killer"),
 ("en","an orphan boy discovers he is a wizard and goes to a magic school"),
 ("en","a heist crew plans to rob a casino vault"),
 ("vi","một nhóm bạn bị mắc kẹt trên hoang đảo và phải tìm cách sống sót"),
 ("vi","cô gái trẻ phát hiện mình có siêu năng lực và phải cứu thế giới"),
 ("vi","thám tử điều tra vụ giết người hàng loạt bí ẩn"),
 ("vi","chàng trai nghèo yêu con gái nhà giàu nhưng gia đình ngăn cấm"),
 ("vi","robot có cảm xúc yêu con người"),
],
"actor": [
 ("en","movies starring Tom Hanks"),("en","films with Leonardo DiCaprio"),("en","Meryl Streep movies"),
 ("en","Jackie Chan action comedy"),("en","Denzel Washington thrillers"),
 ("vi","phim có Thành Long đóng"),("vi","phim của Tom Cruise"),("vi","phim có Keanu Reeves"),
 ("vi","phim của Angelina Jolie"),("vi","phim có Johnny Depp"),
],
"director": [
 ("en","movies directed by Christopher Nolan"),("en","Quentin Tarantino films"),("en","Steven Spielberg directed movies"),
 ("en","Hayao Miyazaki animated films"),("en","Martin Scorsese crime movies"),
 ("vi","phim của đạo diễn Christopher Nolan"),("vi","phim do Steven Spielberg đạo diễn"),
 ("vi","phim của đạo diễn James Cameron"),("vi","phim của Bong Joon-ho"),("vi","phim của đạo diễn Tim Burton"),
],
"vague": [
 ("en","something to watch with my girlfriend tonight"),("en","a movie like Inception but less confusing"),
 ("en","a good movie to watch on a long flight"),("en","movies that make you think about life"),("en","underrated hidden gems from the 90s"),
 ("vi","tối nay xem phim gì với bạn gái"),("vi","phim nào hay để cả nhà cùng xem dịp Tết"),
 ("vi","phim giống Inception nhưng dễ hiểu hơn"),("vi","gợi ý phim hay để suy ngẫm về cuộc sống"),("vi","phim cũ nhưng đáng xem những năm 90"),
],
}
out=[];n=0
for cat,items in Q.items():
    for lang,q in items:
        n+=1; out.append({"qid":f"Q{n:03d}","query":q,"category":cat,"lang":lang})
p=pathlib.Path(__file__).resolve().parents[1]/"queries.jsonl"
p.write_text("".join(json.dumps(o,ensure_ascii=False)+"\n" for o in out),encoding="utf-8")
print(len(out), sum(o["lang"]=="vi" for o in out))
