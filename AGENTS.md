# AGENTS.md

> Internal strategy, pricing, Pro gating and competitor analysis for
> this project live in the private Internal-Docs repo under
> `projects/voicehub/`. Read its README index first before strategy or
> competitor work. Never copy that content into this repo, public or
> private; this repo holds only its own technical docs and neutral
> technical conclusions, with no link back.

## Chống regression — rà diff cũ/mới trước khi báo xong/đẩy (Manh 2027-01-02, áp dụng mọi repo)
- Mỗi đợt viết code mới, xoá code cũ hoặc sửa code: trước khi báo xong/đẩy phải diff với bản gốc/main liên quan và rà lại một lượt toàn bộ phần đã xoá, đã sửa, đã viết mới. Mỗi dòng xoá phải trả lời được: xoá vì sao, hành vi cũ nào mất, có chủ ý và Manh đã duyệt chưa; không trả lời được thì khôi phục.
- Lập checklist hành vi cũ quanh khu vực sửa (spec/doc + code cũ) và đối chiếu từng hành vi còn nguyên sau sửa, không chỉ test tính năng mới. Sửa dùng chung/component/event/hook/state phải rà mọi host/nơi dùng.
- Báo cáo đợt sửa nêu diff đã rà, hành vi cũ đã giữ, phần cố ý bỏ/đổi. Chưa rà diff thì chưa gọi là xong, không đẩy.

## Branch sync rule (Manh 2026-12-30, all repos)

- Sync `main` into a branch only before merging it back into `main`; do not sync separately just because `main` changed workflow/infrastructure, to avoid burning CI runs (especially scarce Mac runners). If the next branch edit needs the new workflow, sync `main` in that same edit round.
