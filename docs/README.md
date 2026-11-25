# pumppan docs 索引

## 目录结构

| 路径 | 放什么 |
|---|---|
| `HANDOFF-pumppan.md` | 当前状态、下一步、环境与产物（接手先读这个） |
| `决策台账.md` | 2026-11-13~11-25 跨会话决策索引：已拍板 / 已实现 / 部分实现 / 未实现 / 已废弃；新会话先看它 |
| `feature/项目优化登记-pumppan.md` | 跨模块优化总登记（O1–O6，按 ROI 排序，只登记不动代码） |
| `pumppan-审查修改意见.md` | 外部审查意见与阻断项（B1–B7） |
| `upstream-pr-candidates.md` | 可提上游的英文通用改动候选 |
| `组件目录规范.md` | UI 组件目录与命名规范 |
| `feature/` | 未完成 / 部分完成的功能设计 |
| `bug/` | 未修复 / 待验证的缺陷 |
| `old/` | 已完成、被取代或意义不大的历史文档 |
| `文件位置表.md` | 所有自建 md 的位置索引（跨 5 棵树，找不到文件先看这里） |

## 归档规则（2026-11-04 用户定稿）

1. **已完成 / 意义不大** → 各树自己的 `docs/old/`。
2. **未完成 / 部分完成** → 统一收进本目录（pumppan），按 `feature/`、`bug/` 分类。
3. **文件名重复**时加来源后缀：`_main`（来自 `controlX2-i18n`）、`_dev`（来自 `controlX2-i18n-dev`）、`_lab`（来自 `controlX2-i18n-lab`）、`_zh`（来自 `controlX2-main-zh`）；pumppan 原生的不加。
4. **两个账本，各管一段**：进度流水看 lab 的 `i18n/WORKLOG.md`；跨会话的决策、半成品与废弃口径看 `docs/决策台账.md`。本目录的设计文档只写「怎么设计、怎么验证」，不重复记进度。

## 已移入的 `_main` 文档（来自 `controlX2-i18n/docs`）

| 文档 | 原路径 | 原因 |
|---|---|---|
| `old/泵能力收敛与自建挡板方案_main.md` | `docs/feature/泵能力收敛与自建挡板方案.md` | 建议稿；结论已被现状推翻，2026-11-13 归档 |
| `old/UI定制设计_main.md` | `docs/feature/UI定制设计.md` | 旧设计，已过时归档（2026-11-12） |
| `old/UI迁移清单_main.md` | `docs/feature/UI迁移清单-controlX2-main-zh-to-i18n.md` | 部分完成，已归档（2026-11-12） |
| `feature/状态索引_main.md` | `docs/feature/README.md` | 状态索引（已完成 / 否决 / 冲突裁决） |
| `组件目录规范.md` | `docs/组件目录规范.md` | 规范，长期有效 |

`controlX2-i18n/docs` 现在只保留 `i18n/编译避坑清单.md` 与 `i18n/i18n-batch-table.md`（常查手册），其余全部归档到该树 `docs/old/`。
