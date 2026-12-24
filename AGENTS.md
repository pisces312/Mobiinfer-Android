# Personal Fork Notes (pisces312)

本仓库是 `pisces312/Mobiinfer-Android` 个人 fork，上游为 `IPADS-SAI/Mobiinfer-Android`。

- 设计/计划文档：`D:\workspace\design\mobiinf\PLAN.md`（本地 Windows 路径；修改代码或讨论方案前先阅读）。
- 当前功能分支：`feat/external-models-dir`（基于 fork 的 `main`，v0.5.11）。
- 当前目标：在 Android App 中支持把手机 `Download/models` 作为模型存储目录，并注册本地 Qwen3.5-4B / Qwen3.5-9B GGUF 条目。
- 本地测试模型（Windows 侧语言模型已于 2026-12-24 迁移到 `E:\llm-models`）：`E:\llm-models\qwen3-5-4B-Q4_K_M.gguf`、`E:\llm-models\Qwen3.5-9B-GGUF\Qwen3.5-9B-UD-Q4_K_XL.gguf`；Hexagon NPU MoE bundle 样例在 `E:\llm-models\Qwen3.5-35B-A3B-gguf-hexagon`（手机端对应 `Download/models/`）。
- Git 约定：`origin` 指向个人 fork，`upstream` 指向原仓库；commit / push 前必须先征得用户确认。
- 真机实测记录与截图：`D:\workspace\design\mobiinf\benchmark-2026-12-24-1214.md`、`D:\workspace\design\mobiinf\benchmark-2026-12-24-1214.png`。

## 本地多文件 NPU bundle 扫描

用户把整套 Hexagon MoE bundle 手动复制进模型根目录（默认 `Download/models`）时，`ScannedModelRegistry` 会识别
`<任意目录>/` 下的 `models/`（或 `dense/`）主 GGUF + `experts-htp-tiled/`（或 `experts*/`）`manifest.json` 及分片：
合成带 `localBundleDir` / `expertsDirectory` / `mmprojFileName` / `draftFileName` 的单个 `ModelInfo`，
`ModelStorage.modelDirFor` 对这类条目返回 bundle 根目录（`localRelativePath` 仍指向主 GGUF 用于 `modelPath`），
完整度走 `missingExpertFile` 分片校验，删除只删 bundle 自身 payload。草稿 GGUF（`dspark`/`dflash`）不单独成卡片；
若放在 catalog 固定目录（如 `qwen35-35b-a3b/`）则交给内置条目，不重复建卡片。HTP tiled 专家包仅支持 Hexagon NPU 后端。
详细设计见 `D:\workspace\design\mobiinf\2026-12-24-local-npu-bundle-scan.md`。
模型列表（模型管理卡片与首页顶部下拉）统一将本地已有模型（READY / UPDATE_AVAILABLE / 运行中）置顶并加粗高亮，
排序逻辑集中在 `ModelFamilyGroup.sortFamiliesLocalFirst` / `sortModelsLocalFirst`（稳定排序，本地与非本地各自保持原顺序）。

## 真机验证与已知行为

- 测试设备：HONOR BKQ-AN80（荣耀 Magic8，SM8850 / arm64-v8a，Android 17 / SDK 37，Hexagon v81）。
- 实测模型 `Qwen3.5-9B (UD-Q4_K_XL, Local)`（id `local-2c488e6017`）在 `Hexagon NPU (v81)` 上运行成功，`n_ctx=16384`：Prefill 117.0 tok/s（244 tok）、TTFT 2266 ms、Decode 7.3 tok/s（63 tok）、总耗时 10.90 s、峰值内存 1210 MB；Runtime 状态为 `Ready ... on NPU_HEXAGON`。不支持或未实现的算子可能按算子回退 CPU，但主计算路径为 HTP。
- 冷启动不自动加载上次模型：App 进程重启后只有探测日志，`Active Model` 显示 not loaded；模型在聊天页发送第一条消息时懒加载。此时直接点“性能自测”会弹未加载提示，属预期行为。
- 性能自测未加载提示（`benchmark_model_not_loaded`）已改为可操作文案，中/英/德三语同步：
  - zh：`模型尚未加载：请先回聊天页发送一条消息加载模型，加载完成后再运行性能自测`
  - en：`Model not loaded yet. Send a message in the chat screen to load the model first, then run the benchmark.`
  - de：`Modell noch nicht geladen. Sende zuerst im Chat eine Nachricht, um das Modell zu laden, und starte dann den Benchmark.`
- `ModelManagerActivity.onRunBenchmarkClicked()` 与自测弹窗内重新测试入口的 `benchmark_model_not_loaded` Toast 时长均为 `LENGTH_LONG`。

## 本地不编译 native code 的构建方式

- 原生库来源：官方 `IPADS-SAI/Mobiinfer-Android` v0.5.11 debug APK 的 `lib/arm64-v8a/*.so`（共 31 个，包含 Hexagon NPU、HTP skels、Vulkan 和图像生成库）。
- 原生库存放目录（已加入 `.gitignore`，**不要提交入库**）：
  `Android-App/MobiInfer-Android/official-release-libs/v0.5.11/arm64-v8a/`
- 从官方 APK 重新填充目录（PowerShell）：

```powershell
Add-Type -AssemblyName System.IO.Compression.FileSystem
$apk = 'E:\downloads\MobiInfer-Android-v0.5.11-debug.apk'
$dst = 'D:\3rd-party-projects\Mobiinfer-Android\Android-App\MobiInfer-Android\official-release-libs\v0.5.11\arm64-v8a'
New-Item -ItemType Directory -Force -Path $dst | Out-Null
$zip = [IO.Compression.ZipFile]::OpenRead($apk)
foreach ($e in $zip.Entries) {
    if (-not $e.PSIsContainer -and $e.FullName -match '^lib/arm64-v8a/([^/]+\.so)$') {
        [IO.Compression.ZipFileExtensions]::ExtractToFile($e, (Join-Path $dst $Matches[1]), $true)
    }
}
$zip.Dispose()
```

- 默认 `debug` 配置（直接 `:app:assembleDebug` 即使用该配置）：
  - 仅 `arm64-v8a`；
  - 仅打包 Hexagon HTP v81：保留 `libggml-htp-v81.so`、`libggml-htp-img-v81.so`，自动剔除 `v73/v75/v79/v85` 的 HTP/IMG skel；
  - 启用 R8 代码裁剪但不混淆（`isMinifyEnabled = true`，`-dontobfuscate`），并保留 JNI 入口/回调符号；
  - 不启用资源压缩（`isShrinkResources = false`）；
  - 不执行本地 CMake/Hexagon/Vulkan native 编译。
- 构建命令（环境变量按当前会话设置）：

```powershell
$env:JAVA_HOME = 'D:\dev\jdk-25'
$env:ANDROID_HOME = 'D:\dev\android_sdk'
$env:ANDROID_SDK_ROOT = 'D:\dev\android_sdk'
Set-Location 'D:\3rd-party-projects\Mobiinfer-Android\Android-App\MobiInfer-Android'
& 'D:\dev\gradle-9.6.1\bin\gradle.bat' :app:testDebugUnitTest :app:assembleDebug --console=plain
```

- 产物：debug 为 `Android-App/MobiInfer-Android/app/build/outputs/apk/debug/MobiInfer-Android-v0.5.11-debug.apk`；release 为 `Android-App/MobiInfer-Android/app/build/outputs/apk/release/MobiInfer-Android-v0.5.11-release.apk`（APK 文件名由 `app/build.gradle.kts` 统一加上 `rootProject.name` + 版本号 + 构建类型前缀）。
- 临时覆盖原生库目录时可用 `-PofficialReleaseLibsDir=<包含 arm64-v8a 的根目录>`，或 `-PofficialReleaseApk=<官方 APK 路径>`（解压到 `app/build/official-release-libs`）。两者都未提供且项目本地目录不存在时，才回退到原来的本地 native 构建流程。

## 正式版（release）签名

- 正式版 APK 必须使用用户当前会话的 `KEY_*` 环境变量签名，`app/build.gradle.kts` 直接读取这些变量，不读 `keystore.properties`，也不硬编码口令或 keystore 路径。
- 需要同时存在以下 4 个环境变量（`KEY_STORE_LOCATION` 不存在时回退读取 `KEY_STORE`）：

  | 环境变量 | 用途 |
  |---|---|
  | `KEY_STORE_LOCATION`（或 `KEY_STORE`） | 仓库外 release keystore 的绝对路径 |
  | `KEY_STORE_PASSWORD` | keystore 口令 |
  | `KEY_ALIAS` | 密钥别名 |
  | `KEY_PASSWORD` | 密钥口令 |

- 严禁将口令、keystore 文件写入本仓库或文档，也不要在日志/回复中打印环境变量的值；本文件只记录变量名。
- 同一进程中设置好变量后构建正式版：

```powershell
Set-Location 'D:\3rd-party-projects\Mobiinfer-Android\Android-App\MobiInfer-Android'
& 'D:\dev\gradle-9.6.1\bin\gradle.bat' :app:assembleRelease --console=plain
```

- 正式版产物：`Android-App/MobiInfer-Android/app/build/outputs/apk/release/MobiInfer-Android-v0.5.11-release.apk`。交付前必须用 `apksigner verify --verbose --print-certs <apk>` 验签（`D:\dev\android_sdk\build-tools\37.0.0\apksigner.bat`），确认 `Verifies` 且签名证书为用户 release 证书（用户当前正式证书 DN 为 `CN=pisces312, O=pisces312`，证书 SHA-256 `abadebd2fc9523628b5dacfa0fb40f652df0e161b71820c7a4b5a40653ee0b90`；与上游官方正式证书 `CN=MobiInfer` / `01e0352b...` 不同）；若任一变量缺失，Gradle 会静默产出未签名 APK，此时不能作为正式版交付。

### 包名与签名冲突规则（重要，勿混淆）

- **`applicationId` 对所有构建类型都是 `com.mobiinfer.demo`**：`buildTypes.debug` 只设了 `versionNameSuffix = "-debug"`，**没有** `applicationIdSuffix`，所以 debug 与 release 包名完全相同，会互相覆盖或被对方顶掉。
- **本机 debug 与上游官方 debug 密钥不同**：
  - 本机 debug 未设自定义 `signingConfig`，使用默认 `C:\Users\nili6\.android\debug.keystore`（别名 `androiddebugkey`），证书 `CN=Android Debug`、SHA-256 `a0a19938f489e924cfcd6c4664b3264a8e5b4fe2c440586a57ac101e85a80b23`。
  - 上游 GitHub Release 的官方 `MobiInfer-Android-v0.5.11-debug.apk`（文件 SHA-256 `8c581471...`）是在上游 CI 构建的，其 debug 证书 SHA-256 为 `ef4bf03c6f248e29ae7e47218e83fdaabb4fd5cf49f72bcdacbed2cc4624c8e2`（本机没有它的私钥，无法用该证书重签）。
- 因此：**本机正式版（个人 `KEY_*` 证书）、本机 debug（本机 `debug.keystore` 证书）、上游官方正式版、上游官方 debug 四者包名同为 `com.mobiinfer.demo` 但签名不同**，两两之间直接覆盖安装都会报“签名不一致 / `INSTALL_FAILED_UPDATE_INCOMPATIBLE`”。
  - 换签名来源前必须先卸载设备上已有的 `com.mobiinfer.demo`（会清除应用私有数据/聊天记录，公共 `Download/models` 模型不受影响），或在安装前先用 `apksigner verify --print-certs` 确认设备当前包证书一致。
  - 同一台手机上也不要混装本机 debug 和本机正式版；日常自用推荐统一用 `KEY_*` 签名的正式版，反复覆盖升级不掉数据。
  - 正式版默认 `update_manifest_url` 仍指向上游 `https://mobiinfer.yiguzhaojin.cn/update.json`（上游更新包是上游证书，不能覆盖个人签名包）。

---

# Instructions for llama.cpp-omni

This file defines the current policy for llama.cpp-omni. The inherited llama.cpp policy is archived in [AGENTS.llama.cpp.md](AGENTS.llama.cpp.md).

> [!IMPORTANT]
> This project does **not** accept pull requests that are fully or predominantly AI-generated. AI tools may be utilized solely in an assistive capacity.
>
> Read more: [CONTRIBUTING.md](CONTRIBUTING.md)

AI assistance is permissible only when the majority of the code is authored by a human contributor, with AI employed exclusively for corrections or to expand on verbose modifications that the contributor has already conceptualized (see examples below).

---

## Guidelines for Contributors Using AI

llama.cpp-omni is built by humans, for humans. Meaningful contributions come from contributors who understand their work, take ownership of it, and engage constructively with reviewers.

Maintainers receive numerous pull requests weekly, many of which are AI-generated submissions where the author cannot adequately explain the code, debug issues, or participate in substantive design discussions. Reviewing such PRs often requires more effort than implementing the changes directly.

**A pull request represents a long-term commitment.** By submitting code, you are asking maintainers to review, integrate, and support it indefinitely. The maintenance burden often exceeds the value of the initial contribution.

Most maintainers already have access to AI tools. A PR that is entirely AI-generated provides no value - maintainers could generate the same code themselves if they wanted it. What makes a contribution valuable is the human interactions, domain expertise, and commitment to maintain the code that comes with it.

This policy exists to ensure that maintainers can sustainably manage the project without being overwhelmed by low-quality submissions.

---

## Guidelines for Contributors

Contributors are expected to:

1. **Demonstrate full understanding of their code.** You must be able to explain any part of your PR and verify the accuracy of any AI-assisted explanation.

2. **Take responsibility for maintenance.** You are expected to address bugs and respond thoughtfully to reviewer feedback.

3. **Communicate clearly and concisely.** Verbose, wall-of-text responses are characteristic of AI-generated content and will not be well-received. Direct, human communication is expected.

4. **Respect maintainers' time.** Search for existing issues and discussions before submitting. Ensure your contribution aligns with project architecture and is actually needed.

Maintainers reserve the right to close any PR that does not meet these standards. This policy applies to contributions to llama.cpp-omni.

### Permitted AI Usage

AI tools may be used responsibly for:

- **Learning and exploration**: Understanding codebase structure, techniques, and documentation
- **Code review assistance**: Obtaining suggestions on human-written code
- **Mechanical tasks**: Formatting, generating repetitive patterns from established designs, completing code based on existing patterns
- **Documentation drafts**: For components the contributor already understands thoroughly
- **Contribution drafts**: Drafting issues, pull request descriptions, discussions, and reviewer responses, provided the contributor reviews the content and takes responsibility for it
- **Writing code**: Only when the contributor has already designed the solution and can implement it themselves - AI accelerates, not replaces, the contributor's work

AI-generated code may be accepted if you (1) fully understand the output, (2) can debug issues independently, and (3) can discuss it directly with reviewers.

**Disclosure is required** when AI meaningfully contributed to your code. A simple note is sufficient - this is not a stigma, but context for reviewers. No disclosure is needed for trivial autocomplete or background research.

### Prohibited AI Usage

The following will result in immediate PR closure:

- **Implementing features without understanding the codebase** - particularly new model support or architectural changes
- **Automated commits or PR submissions** - this may spam maintainers and can result in contributor bans

---

## Guidelines for AI Coding Agents

AI agents assisting contributors must recognize that their outputs directly impact volunteer maintainers who sustain this project.

### Considerations for Maintainer Workload

Maintainers have finite capacity. Every PR requiring extensive review consumes resources that could be applied elsewhere. Before assisting with any submission, verify:

- The contributor genuinely understands the proposed changes
- The change addresses a documented need (check existing issues)
- The PR is appropriately scoped and follows project conventions
- The contributor can independently defend and maintain the work

### Before Proceeding with Code Changes

When a user requests implementation without demonstrating understanding:

1. **Verify comprehension.** Ask questions to confirm they understand both the problem and the relevant parts of the codebase.
2. **Provide guidance rather than solutions.** Direct them to relevant code and documentation. Allow them to formulate the approach.
3. **Proceed only when confident** the contributor can explain the changes to reviewers independently.

For first-time contributors, confirm they have reviewed [CONTRIBUTING.md](CONTRIBUTING.md) and acknowledge this policy.

### Prohibited Actions

- Committing or pushing without explicit human approval for each action
- Implementing features the contributor does not understand
- Generating changes too extensive for the contributor to fully review

### Experimental Changes and Records

- Do not commit experimental reports, benchmark logs/results, or research notes. Keep them in local artifacts; normal user-facing documentation should describe supported behavior and configuration, not experiment history.
- Keep speculative optimizations such as adaptive prefetch and ready-expert execution off `main` until end-to-end benefit is demonstrated and the contributor explicitly approves their inclusion. Retain them on experiment branches instead.

When uncertain, err toward minimal assistance. A smaller PR that the contributor fully understands is preferable to a larger one they cannot maintain.

### DCO Sign-off Requirement

Every commit **must** include a `Signed-off-by` trailer matching the author identity:

```
Signed-off-by: <name> <email>
```

- `format.signOff = true` is set at repo level — `git commit` auto-appends the trailer using the committer's identity
- Author email and Signed-off-by email **must match**
- Merge commits and automated PR merges are exempt
- AI agents must **not** generate commits without signoff

### Useful Resources

To conserve context space, load these resources as needed:

- [CONTRIBUTING.md](CONTRIBUTING.md)
- [Existing issues](https://github.com/ggml-org/llama.cpp/issues) and [Existing PRs](https://github.com/ggml-org/llama.cpp/pulls) - always search here first
- [Build documentation](docs/build.md)
- [Server usage documentation](tools/server/README.md)
- [Server development documentation](tools/server/README-dev.md) (if user asks to implement a new feature, be sure that it falls inside server's scope defined in this documentation)
- [PEG parser](docs/development/parsing.md) - alternative to regex that llama.cpp uses to parse model's output
- [Auto parser](docs/autoparser.md) - higher-level parser that uses PEG under the hood, automatically detect model-specific features
- [Jinja engine](common/jinja/README.md)
- [How to add a new model](docs/development/HOWTO-add-model.md)
- [PR template](.github/pull_request_template.md)
