# 个人 fork 开发约定

本仓库为 `pisces312/Mobiinfer-Android`。`origin` 指向 fork，`upstream` 指向 `IPADS-SAI/Mobiinfer-Android`。提交或推送前须征得用户确认。向上游提 PR 时使用独立分支，目标为上游 `dev`（仅发布/hotfix 合入 `main`）。

修改代码或讨论方案前先读 `D:\workspace\design\mobiinf\PLAN.md`。真机测试数据、截图及模型路径见该文档，性能自测基准见 §10。实验记录保留在仓库外。

## 测试版与官方正式版

- fork 目前只构建 `debug` 测试版。测试版使用本机 Android debug 签名，应用 ID 为 `com.mobiinfer.demo.debug`，桌面显示「MobiInfer 测试版」（英语为 MobiInfer Test）。Kotlin 命名空间仍为 `com.mobiinfer.demo`。
- 官方正式版的应用 ID 为 `com.mobiinfer.demo`，可与新版 fork 测试版同时安装。两者的聊天记录、设置和应用私有模型目录各自独立。测试版可重新授权访问公共 `Download/models`，继续使用已放在公共目录的模型。
- 旧 fork 使用 `com.mobiinfer.demo`，升级到带后缀的测试版时，系统会另装一个应用。旧 fork 的私有数据不会随包名变化迁移。设备上的旧 fork 仍占用官方包名，换装同包名的官方版前需备份旧应用数据。
- fork 测试版用新 APK 手动更新。同包名的测试版可用同一 debug 签名覆盖升级。测试版关闭上游 OTA 更新。

## Windows 构建与验收

测试版默认走 `:app:assembleDebug`，复用同版本上游 debug APK 的 `arm64-v8a` 原生库。默认打包 Hexagon HTP v81，包括聊天与图像生成的 skel。R8 裁剪代码并保留 JNI 入口和回调，关闭混淆与资源裁剪。

优先读取 `Android-App/MobiInfer-Android/official-release-libs/v0.5.16.1/arm64-v8a/`。该目录已忽略，可用 `-PofficialReleaseLibsDir=<含 arm64-v8a 的目录>` 覆盖，也可用 `-PofficialReleaseApk=<同版本上游 debug APK>` 让 Gradle 提取。原生库缺失且未指定覆盖时，Gradle 会走 CMake 构建。

```powershell
$env:JAVA_HOME = 'D:\dev\jdk-25'
$env:ANDROID_HOME = 'D:\dev\android_sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
Set-Location 'D:\3rd-party-projects\Mobiinfer-Android\Android-App\MobiInfer-Android'
& 'D:\dev\gradle-9.6.1\bin\gradle.bat' :app:assembleDebug --console=plain
& 'D:\dev\gradle-9.6.1\bin\gradle.bat' :app:testDebugUnitTest --console=plain
```

当前产物为 `app/build/outputs/apk/debug/MobiInfer-Android-v0.5.16.1-debug.apk`，路径相对于 Android Gradle 项目。交付前用 `aapt dump badging` 核对包名和版本，用 `apksigner verify --verbose --print-certs` 验证本机 debug 签名。构建产物留在 Git 忽略的构建目录，签名凭据存放在仓库外。

## 本地模型与自测

- fork 默认尝试从 `Download/models` 扫描 GGUF，未授权时回退应用内部目录。在模型管理页可切换目录。Android 11 及以上使用公共目录前需授予「所有文件访问权限」。
- `ScannedModelRegistry` 将主 GGUF、专家分片、投影器和草稿归为一个 Hexagon MoE bundle。固定 catalog 路径由内置条目管理。HTP tiled bundle 需要 Hexagon NPU。详细目录约定见 `D:\workspace\design\mobiinf\2026-12-24-local-npu-bundle-scan.md`。
- 模型管理与首页下拉把本地可用模型置顶。排序在 `ModelFamilyGroup.sortFamiliesLocalFirst` 和 `sortModelsLocalFirst` 中维护。
- 冷启动后，模型可由顶部电源按钮手动启动，或在聊天页发送首条消息时加载。性能自测需要模型已加载。报告中的 Peak Process RSS 是进程内存指标，日志字段为 `peak_ram`。口径与限制见 `PLAN.md` §10。

## Fork 独有功能与合并不变量

以下为 fork 相对 `upstream/main` 的私有改动（截至上游 `v0.5.16.1`）。合并冲突多发生在「上游重构了函数骨架、fork 改了内部行为」处；解冲突原则是**保留上游新骨架与修复，把 fork 的行为钩子嵌回去**，不要整段取 HEAD 覆盖上游修复。Kotlin 文件路径前缀均为 `app/src/main/java/com/mobiinfer/demo/`（相对于 `Android-App/MobiInfer-Android`）。

| 独有功能 | 主要文件与符号 | 合并时必须保留的不变量 |
| --- | --- | --- |
| 测试版包名隔离、关闭 OTA | `app/build.gradle.kts`（`applicationIdSuffix = ".debug"`、debug `resValue("string", "update_manifest_url", "")`）、`app/src/debug/AndroidManifest.xml`、`app/src/debug/res/values*/strings.xml`、`OtaUpdateCoordinator.isEnabled` | debug 包名保持 `.debug`；`update_manifest_url` 为空且 `isEnabled` 守卫不被删（防上游差分/整包 OTA 拉取上游签名包）；debug 标签键为 `fork_debug_app_name`（中「MobiInfer 测试版」/英 `MobiInfer Test`），不要误改回 `app_name` |
| 复用官方原生库的免 native 构建 | `app/build.gradle.kts`（`officialReleaseVersion`、`useOfficialReleaseLibs`、`prepareDebugOfficialLibs` 仅留 HTP v81、`stage*OfficialLinuxShellAssets`、debug R8 不混淆且不裁资源、APK 命名）、`proguard-rules-debug.pro` | 上游版本升级时同步 `officialReleaseVersion` 与本文件原生库/产物路径；保留「有官方库时跳过本地 CMake native 编译与 `prepare.py` 编译 PRoot」分支，否则 Windows 会触发完整 native 构建 |
| `Download/models` 存储与多根本地扫描 | `ModelPrefsStore`（`model_storage_mode` 默认 `downloads`）、`ModelStorage`（`modelDirFile`/`effectiveModelStorageMode`/`localRoot`）、`ModelInfo.localRootPath`、`LocalModelInfo.kt`、`ScannedModelRegistry`（`refresh` 的 `mergeScanResults` 与写 `localRootPath`）、`AndroidManifest.xml`（`MANAGE_EXTERNAL_STORAGE`、`requestLegacyExternalStorage`） | 以「上游扫描/导入骨架 + fork 三处根合并」方式合并：`refresh` 合并只读引用、`importRoot`、活动模型根三处并经 `mergeScanResults` 按物理主文件去重、消跨根 id 冲突；`localRoot` 优先级为 `localRootPath` → `localSourcePath` 父目录 → `importRoot`；快照持久化 `localRootPath`；公共目录模式禁用 orphan 扫描与删除；id 前缀统一 `local-` |
| 本地 MoE bundle 识别与安全删除 | `ScannedModelRegistry`（`detectLocalBundles`、`localBundleDir`/`expertsDirectory`/`draftFileName` 合成与快照字段）、`ModelStorage`（`modelDirFor` 返回 bundle 根、`deleteModelPayload`/`deletePayloadInRoot`/`deleteLocalPayloadInRoot`） | 草稿 GGUF 不单独成卡，catalog 固定目录交给内置卡片；删除按来源分四类处理（只读引用仅取消登记、私有副本走 `LocalModelImport.removeCopy`、公共目录扫描模型只删自身 payload、内置目录模型走 `deleteCatalogFiles`），不删公共父目录或兄弟文件；`RESERVED_MODEL_DIR_NAMES` 含 `.trash` 及 `shared`/`tmp`/`cache`/`downloads` 等 |
| 本地可用模型置顶、仅选中项高亮 | `ModelFamilyGroup`（`sortFamiliesLocalFirst`/`sortModelsLocalFirst`）、`ModelAdapter`、`MainActivity`/`ModelManagerActivity` 列表刷新处 | 稳定排序（本地与非本地各自保持原顺序）；本地已下载不单独高亮底色，卡片高亮只表示当前选中项 |
| 手动电源启停与运行时互斥 | 新增 `ModelRuntimeController.kt`（`withExclusiveRuntime`）、`ModelRuntimeTogglePolicy.kt`、`ic_power.xml`、`activity_main.xml` 电源按钮、`MainActivity`（`modelRuntimeController`）、`ChatModelSessionCoordinator`、`LocalApiSettingsController`（`isModelRuntimeBusy`）、`DeviceCompatibilityNoticeController.isShowing` | 冷启动不自动加载模型（电源按钮手动启动或首条消息懒加载）；聊天内联加载卸载与 `loadWeights` 必须包在 `withExclusiveRuntime` 内，并保留上游加载前后的 `checkHexagonQuarantine(true)`；`explainBusy` 先判 `modelRuntimeController.isOperationInProgress`（`model_power_engine_busy`），再走 `MainActivityLifecycleGuard.resolveBusyReason`；本地 API 开关在 runtime 忙时禁用 |
| 自测提示与 RSS 口径 | `BenchmarkReport`（`Peak Process RSS`）、`benchmark_model_not_loaded` 中/英/德文案、`ModelDiagnosticsAndBenchmarkCoordinator` | 自测未加载提示保留「先点顶部电源或发消息加载」的可操作指引；报告标签保持 `Peak Process RSS` |
| 后台运行公共设置区（防杀后台） | 新增 `BackgroundSettingsController.kt`、`VendorBackgroundSettings.kt`、`activity_model_manager.xml` 底部公共区域、`ModelManagerActivity` | 仅放在模型配置页两个 `group_*` 之外的公共区域（语言/图像 Tab 均可见），不加抽屉入口、不加独立 FGS、不改生命周期与模型释放逻辑；所有按钮满足 `minHeight`/`minWidth` ≥48dp（或高度 ≥48dp），否则过不了 UI 静态门禁 |
| HF 下载镜像与顺序回退 | `ModelDownloadMirrors`（`hfMirrorUrl`、`rewriteHfUrlOrigin`、`shouldPrioritizeMirrorSources`）、`ModelDownloader`（`FileSpec.orderedFailover`、`downloadFileMultiSource` 的 `orderedFailover` 分支）、`ResidualAdapterManager`、`ModelPrefsStore`、`ModelManagerActivity` 设置项、`HfMirrorEndpointTest` | 镜像开启时镜像源排最前且多源走 `orderedFailover` 顺序回退，不被竞速抢走：多源时逐源递归调用单源 `downloadFileMultiSource`（落到上游新 `ModelDownloadHttp.transfer`），保留 `expectedSha256`/`expectedMd5`/`expectedBytes`/`beforeWrite`（bundle 的 `coverBundleWrite`），`CancellationException`（含 `DownloadStoppedException`）直接抛出；`directUrl` 的官方 HF 链接同样经 `rewriteHfUrlOrigin` 走镜像 |

### 与上游 PR 的重叠关系（决定冲突时向哪边靠拢）

- **PR #734（本地 GGUF 导入，已合并上游）**：`localSourcePath` 只读引用、`importRoot`、`directModel`、系统选择器导入及上游后续加的 VoxCPM 本地 TTS 扫描（`ttsModels`）均属于上游代码，合并时直接采用上游实现再叠加 fork 的 `localRootPath` 与 `Download/models` 逻辑。不要恢复旧的 `qwen35-4b`/`qwen35-9b` 静态占位条目（旧 id 兼容映射保留在 `ModelInfo.findModelFor`）。
- **PR #863（HF 下载镜像，2026-12-31 核查仍 OPEN、未合并，目标 `dev`）**：HF 镜像当前是 fork 独有。若后续上游合入 #863 或自行实现镜像设置，优先切换到上游实现并删除 fork 重复代码，同时核对「镜像优先 + 失败顺序回退（非竞速）」语义仍在。核查命令：`gh pr view 863 --repo IPADS-SAI/Mobiinfer-Android --json state,mergedAt,baseRefName`。
- **PR 目标分支**：上游日常功能 PR 目标为 `dev`（`main` 用于发布/hotfix）。核查上游基线时以 `upstream/main` 最新 tag 为准，不要用较旧的 `upstream/dev` HEAD 覆盖 `main` 上的 hotfix。

## 同步上游的操作清单

1. `git fetch upstream --prune --tags`；确认最新 release tag 与 `upstream/main` 的树是否一致（`git rev-parse <tag>^{tree} upstream/main^{tree}`），并查 PR #863 状态决定 HF 镜像去留。
2. 在 `D:\3rd-party-projects\Mobiinfer-Android` 确认 `main` 干净，`git branch backup/pre-upstream-<ver> main` 做本地备份（只建本地分支，不推 `origin`）。准备官方 `<tag>` debug APK（`gh release download <tag> --repo IPADS-SAI/Mobiinfer-Android --pattern '*-debug.apk' --pattern SHA256SUMS` 到 `E:\downloads` 下独立目录并先校验 `SHA256SUMS`），用 Python `zipfile` 提取 `lib/arm64-v8a/*.so` 与 `assets/linux-shell/` 到 `Android-App/MobiInfer-Android/official-release-libs/v<ver>/`（本机 PowerShell `Add-Type` 会被安全策略拦截；`official-release-libs/` 已 gitignore）。
3. `git merge --no-ff --no-commit upstream/main`；按上表解冲突，同步 `officialReleaseVersion` 与本文件的 `official-release-libs` 路径和 APK 文件名，然后 `git add` 后 `git commit -s -m "Merge upstream v<ver> into fork"`（fork 功能改动单独成 commit 时同样带 `-s`，author 与 signoff 邮箱一致）。
   - 注意：`check-ui-static-guards.py --base upstream/main` 用 `git diff <base>...HEAD` 检查**已提交**内容。未提交 merge 就运行会因旧 merge-base 把上游新按钮误报为 fork 新增（典型是上游自带 `<48dp` 按钮）。若提交后仍报 `touch_target_min_48dp`，说明对应行确实在 fork 相对上游的 diff 中，按上游写法或补 `minHeight="48dp"` 处理。
4. 验收三件套（环境用 `JAVA_HOME=D:\dev\jdk-25`、`ANDROID_HOME=ANDROID_SDK_ROOT=D:\dev\android_sdk`、`D:\dev\gradle-9.6.1\bin\gradle.bat`）：
   - `python scripts/ci/check-static-guards.py` 与提交后的 `python scripts/ci/check-ui-static-guards.py --base upstream/main`；
   - `:app:testDebugUnitTest`（当前基线 **1670 项全过**，0 failure / 0 error；后续上游增删测试时以当次总数为准）；
   - `:app:assembleDebug`，再执行 `gradle --stop`。
   - Windows 宿主已知陷阱（fork 已在 `c519ebc9` 修过，上游若改回 `.path` 或新增 `fileKey()` 断言会复发）：`ModelStorage.resolveLocalScannedFile`/`completeOmniFile` 明确拒绝 `\`，所有 `relativeTo` 传参必须用 `.invariantSeparatorsPath`（Android 上就是 `/`，对真机零行为变化）；本机 NTFS 的 `BasicFileAttributes.fileKey()` 可能返回 `null`，测试比较 inode 身份时复用 `ModelDownloadTransactionTest.hostFileIdentity` 的硬链接锚点 + `Files.isSameFile` 写法。遇到新增单测失败先区分「上游自身 Windows 宿主问题」与真实回归，不要把 fork 改动改坏来迎合错误假设。
5. 经用户确认后 `git push origin main`（正常为快进）。交付前用 `aapt dump badging` 核对 `com.mobiinfer.demo.debug` 和 `*-debug` 版本，用 `apksigner verify --print-certs` 核对 v2 debug 证书 SHA-256 为 `a0a19938f489e924cfcd6c4664b3264a8e5b4fe2c440586a57ac101e85a80b23`，再把 APK 复制为 `E:\downloads\MobiInfer-Test-v<ver>.apk`。详细设计、历次合并记录与真机基准同步追加到 `D:\workspace\design\mobiinf\PLAN.md`。

---

# Instructions for llama.cpp-omni

---

**We welcome AI-assisted and fully AI-generated contributions.** Contributors and authorized AI agents are welcome to propose changes, edit the project, write and run tests, commit code, push branches, and open or update pull requests. This includes fixes, features, documentation, and code review.

We evaluate every contribution on its usefulness, correctness, and maintainability. There is no minimum share of human-written code. The contributor who submits or authorizes a change takes responsibility for it and helps address review feedback.

## Working on a change

- Check existing issues and pull requests for related work. Keep the change focused and explain the problem it solves.
- Follow the contributor's instructions and the repository's permissions. Authorization to submit a PR covers the commits and branch pushes needed to prepare and revise it. Merging still requires authorization and the usual repository checks.
- Review the diff, run relevant tests, and report what passed, failed, or could not be tested. Distinguish host tests from device validation.
- Briefly describe substantial AI involvement in the PR. Routine autocomplete needs no disclosure.
- Respect other contributors' work. Avoid duplicate submissions and keep credentials, private data, and build artifacts out of commits.

See [CONTRIBUTING.md](CONTRIBUTING.md) for the contribution process. The [archived upstream instructions](AGENTS.llama.cpp.md) are historical context.

## Experimental Changes and Records

- Do not commit experimental reports, benchmark logs/results, or research notes. Keep them in local artifacts; normal user-facing documentation should describe supported behavior and configuration, not experiment history.
- Keep speculative optimizations such as adaptive prefetch and ready-expert execution off `main` until end-to-end benefit is demonstrated and the contributor explicitly approves their inclusion. Retain them on experiment branches instead.

## DCO Sign-off Requirement

Every commit **must** include a `Signed-off-by` trailer matching the author identity:

```
Signed-off-by: <name> <email>
```

- `format.signOff = true` is set at repo level — `git commit` auto-appends the trailer using the committer's identity
- Author email and Signed-off-by email **must match**
- Merge commits and automated PR merges are exempt
- AI agents must **not** generate commits without signoff

## Useful Resources

To conserve context space, load these resources as needed:

- [CONTRIBUTING.md](CONTRIBUTING.md)
- [Existing issues](https://github.com/IPADS-SAI/Mobiinfer-Android/issues) and [Existing PRs](https://github.com/IPADS-SAI/Mobiinfer-Android/pulls) - always search here first
- [Build documentation](docs/build.md)
- [Server usage documentation](tools/server/README.md)
- [Server development documentation](tools/server/README-dev.md) (if user asks to implement a new feature, be sure that it falls inside server's scope defined in this documentation)
- [PEG parser](docs/development/parsing.md) - alternative to regex that llama.cpp uses to parse model's output
- [Auto parser](docs/autoparser.md) - higher-level parser that uses PEG under the hood, automatically detect model-specific features
- [Jinja engine](common/jinja/README.md)
- [How to add a new model](docs/development/HOWTO-add-model.md)
- [PR template](.github/pull_request_template.md)
- [Negative results & hardware invariants](docs/mobiinfer-negative-results.md) - verified dead ends, falsified hypotheses, and hard engine/HTP/UFS invariants
