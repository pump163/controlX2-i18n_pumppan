# pumppan → GitHub 手动推送手册（下次照抄）

> 本文件只在本机磁盘，被 GitHub 排除配置挡在仓库外；Gitee 侧不受影响。

## 约定（硬约束）

- **日常只推 Gitee**：`git push i18n-origin pumppan`；本机 git 不配置 GitHub 远程，agent 不主动推 GitHub。
- **不开 / 不提 PR**：不向上游 `jwoglom/controlX2`、`jwoglom/pumpX2` 开 PR；既有上游 PR 维持现状，不擅自关闭、合并或改稿。
- **GitHub 仅手动推**：确需向 fork `pump163/controlX2` 推送时，由用户本人在浏览器或经其明确确认的手动命令执行；agent / MCP 连接器不得代开 PR、不得主动推 GitHub。

## 0. 前提与边界

- 工作树：`D:\Programming\controlX2-i18n_pumppan`，分支 `pumppan`（Gitee 同步脚本正在用这条分支，**不要在这里提交**）。
- GitHub 目标：`https://github.com/pump163/controlX2`，分支 `pumppan`（独立分支，不发 PR），并设为该仓库默认分支。
- Gitee `i18n-origin`（`gitee.com/pumppan/controlX2-i18n`）保持现状：docs 保留、内容不变，不得把这次的剔除提交推过去。
- 上游 `jwoglom/controlX2` 的 main/dev 继承且未修改的文件（`.idea/*.xml`、`.claude/`、`.codex/`、`.github/`、`gradlew*`、`gradle/`、`README.md`、`AGENTS.md`、`NIGHTSCOUT.plan.md`、`debug.keystore`）一律保留。

## 1. 排除配置（已存在，按需挂载）

- `D:\Programming\controlX2-i18n\.git\worktrees\controlX2-i18n_pumppan\pumppan-github\config`
- `D:\Programming\controlX2-i18n\.git\worktrees\controlX2-i18n_pumppan\pumppan-github\exclude`

规则摘要：`docs/`、`*.txt`、`build/`、`.gradle/`、`.kotlin/`、`.idea` 运行时缓存、`local.properties`、`*.apk` 等全部不追踪；源码、gradle wrapper、`debug.keystore` 保留。

验证（应只看到 `docs/*` 命中，源码不命中）：

```powershell
cd D:\Programming\controlX2-i18n_pumppan
$cfg = 'D:/Programming/controlX2-i18n/.git/worktrees/controlX2-i18n_pumppan/pumppan-github/config'
git -c include.path=$cfg check-ignore -v --no-index docs/HANDOFF-pumppan.md
git -c include.path=$cfg check-ignore -v --no-index mobile/src/main/res/values/strings.xml
```

## 2. 造一个独立快照分支（不碰本机 pumppan）

```powershell
cd D:\Programming\controlX2-i18n_pumppan
git switch -c gh-pumppan-snapshot
git rm -r --cached docs            # 只移出索引，磁盘文件保留
git commit -m "pumppan: BLE link hardening, query convergence, scheduled bolus wizard" `
            -m "GitHub branch tracks program sources only. Docs are untracked here and stay on disk; no history rewrite."
```

说明：只提交 docs 的移除；工作区里未提交的源码改动（Notifications.kt、PumppanBolusLedgerCard.kt、ScheduledBolus*.kt、strings.xml ×2）保持原样，不进入这次推送。

## 3. 推送（绕过本机 push guard，仅对本次命令生效）

仓库装了 pre-push 守卫（`D:\Programming\controlX2-i18n\.git\hooks\pre-push`，只允许推 `i18n-origin`）。本次是明确要推 GitHub，用一次性 `core.hooksPath` 指到不存在目录跳过，**不改守卫文件、不改全局配置**：

```powershell
$env:GIT_TERMINAL_PROMPT = '0'
git -c core.hooksPath=D:/nonexistent-hooks `
    -c http.postBuffer=524288000 `
    -c http.lowSpeedLimit=0 `
    -c http.lowSpeedTime=999999 `
    push https://github.com/pump163/controlX2.git gh-pumppan-snapshot:pumppan --progress
```

网络时断时续：失败就原样重跑，通常第二次能过。

## 4. 设为默认分支（两步确认，缺一步就不生效）

GitHub → `pump163/controlX2` → Settings → General → Default branch：

1. 点 `zh` 右侧的切换图标 → 对话框选 `pumppan` → 点 `Update`；
2. **随后会再弹一个确认框**“Update default branch … I understand, update the default branch.”，必须再点这个按钮，否则前一步等于没做。
3. 成功后页面顶部提示 `Default branch changed to pumppan`，字段显示 `pumppan`。

验证：

```powershell
$h=@{'User-Agent'='ps'}
(Invoke-RestMethod 'https://api.github.com/repos/pump163/controlX2' -Headers $h).default_branch   # 期望 pumppan
```

## 5. 推送后恢复本机状态（保证 Gitee 工作流不受影响）

```powershell
cd D:\Programming\controlX2-i18n_pumppan
git stash push -u -m "before-return"   # 或者先提交：有未提交改动时，别硬切
git switch pumppan
git stash pop                          # 有 stash 才需要
git branch -D gh-pumppan-snapshot
git status --porcelain   # 期望：源码改动仍在，无 docs 删除
```

**血的教训（2026-11-15）**：从快照分支切回 `pumppan` 时，因为 docs 在快照分支未跟踪、在 `pumppan` 已跟踪，`git switch` 会报 “Please move or remove them before you switch branches” 并中止；此时用 `git switch -f` 会**连带丢弃所有未提交的源码改动**（本次丢了 Notifications.kt、PumppanBolusLedgerCard.kt、ScheduledBolusNotifications.kt、ScheduledBolusRuntime.kt 四个文件的改动）。正确做法是先 `git stash push -u` 再切。

## 6. 推送结果核对（2026-11-15 实测）

- 分支 `pumppan` 提交 `f3796d5`，725 个 blob（736 减去 docs 11），`docs/*` 为 0，`.kt` 450 个。
- 默认分支：曾切到 `pumppan`，因同步工作流依赖 `zh`，已回切 `zh`（API 复核 `default_branch=zh`）。

## 8. 默认分支必须保持 `zh`（工作流硬约束）

- `sync-github-to-gitee.yml`（`schedule: 0 20 * * *`）注释里写明：**schedule 只在仓库默认分支生效，本文件必须放在 `zh`**。`pumppan` 分支没有这个文件，把默认分支切成 `pumppan` 会让每天 04:00（北京时间）的 GitHub→Gitee 镜像同步静默停摆。
- `android.yml`、`compose-previews.yml` 只在 `main`/`dev` 的 push、PR 上触发，和默认分支无关；`pumppan` 分支推送不触发任何 CI（实测无 run 产生）。
- 结论：`pumppan` 只做普通分支，fork 的默认分支保持 `zh`。若哪天必须把 `pumppan` 设为默认，得同时把 `sync-github-to-gitee.yml` 放进 `pumppan` 分支，否则同步会断。


## 7. 文案回捞（万一又丢了未提交改动）

`mobile/build/intermediates/incremental/release/mergeReleaseResources/merged.dir/values/values.xml` 与 `values-zh-rCN/values-zh-rCN.xml` 保存了上一次 release 编译时的完整字符串，可用于还原 `strings.xml`。本次据此还原：

- `scheduled_field_interval`：`Interval (min)` / `间隔（分钟）`
- `scheduled_tab_hint`：`Three rows, one check. Bolus 1 sends now; 2–3 remind you when due.` / `三行一次校验。第 1 笔立即发出，第 2–3 笔到点提醒确认。`
- 新增 `scheduled_bolus_due_alert_title`、`scheduled_bolus_due_alert_text`（中英各一条）

