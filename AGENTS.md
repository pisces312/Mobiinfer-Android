# 个人 fork 开发约定

本仓库为 `pisces312/Mobiinfer-Android`。`origin` 指向 fork，`upstream` 指向 `IPADS-SAI/Mobiinfer-Android`。提交或推送前须征得用户确认。向上游提 PR 时使用独立分支，目标为上游 `main`。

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
