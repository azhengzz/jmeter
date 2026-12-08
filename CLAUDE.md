# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 1. Think Before Coding

**Don't assume. Don't hide confusion. Surface tradeoffs.**

Before implementing:
- State your assumptions explicitly. If uncertain, ask.
- If multiple interpretations exist, present them - don't pick silently.
- If a simpler approach exists, say so. Push back when warranted.
- If something is unclear, stop. Name what's confusing. Ask.

## 2. Simplicity First

**Minimum code that solves the problem. Nothing speculative.**

- No features beyond what was asked.
- No abstractions for single-use code.
- No "flexibility" or "configurability" that wasn't requested.
- No error handling for impossible scenarios.
- If you write 200 lines and it could be 50, rewrite it.

Ask yourself: "Would a senior engineer say this is overcomplicated?" If yes, simplify.

## 3. Surgical Changes

**Touch only what you must. Clean up only your own mess.**

When editing existing code:
- Don't "improve" adjacent code, comments, or formatting.
- Don't refactor things that aren't broken.
- Match existing style, even if you'd do it differently.
- If you notice unrelated dead code, mention it - don't delete it.

When your changes create orphans:
- Remove imports/variables/functions that YOUR changes made unused.
- Don't remove pre-existing dead code unless asked.

The test: Every changed line should trace directly to the user's request.

## 4. Goal-Driven Execution

**Define success criteria. Loop until verified.**

Transform tasks into verifiable goals:
- "Add validation" → "Write tests for invalid inputs, then make them pass"
- "Fix the bug" → "Write a test that reproduces it, then make it pass"
- "Refactor X" → "Ensure tests pass before and after"

For multi-step tasks, state a brief plan:
```
1. [Step] → verify: [check]
2. [Step] → verify: [check]
3. [Step] → verify: [check]
```

Strong success criteria let you loop independently. Weak criteria ("make it work") require constant clarification.

## Build System

JMeter uses Gradle 8.5 with Kotlin DSL. The build requires Java 17+ but targets Java 8 compatibility.

**Common commands:**
```bash
./gradlew build              # Full build with tests
./gradlew build -x test      # Build without tests
./gradlew runGui             # Build and launch JMeter GUI
./gradlew createDist         # Build and populate lib/ directory
./gradlew test               # Run unit tests
./gradlew check              # Run tests + style checks
./gradlew spotlessApply      # Auto-fix code formatting
./gradlew checkstyleAll      # Verify code style compliance
```

**Testing specific modules:**
```bash
./gradlew :src:core:test
./gradlew :src:components:test
./gradlew :src:jorphan:test
./gradlew test --tests org.apache.jmeter.assertions.DurationAssertionTest
```

**Optional quality checks (disabled by default):**
```bash
./gradlew build -Pspotbugs                      # Enable SpotBugs
./gradlew build -PenableErrorprone              # Enable ErrorProne
./gradlew build -PenableCheckerframework        # Enable nullness checks
./gradlew jacocoTestReport -Pcoverage           # Generate coverage report
```

**Build parameters:**
- `-PjdkBuildVersion=11` - Use custom JDK for building
- `-PjdkTestVersion=21` - Use custom JDK for testing
- `-PskipCheckstyle` - Skip code style checks
- `./gradlew parameters` - List all available parameters

See [gradle.md](gradle.md) for comprehensive command reference.

### Build Troubleshooting

**Gradle wrapper network timeout:**
If `./gradlew` fails to download Gradle due to network issues, use system Gradle instead:
```bash
gradle build              # Use system Gradle instead of wrapper
gradle runGui             # Build and launch GUI with system Gradle
```

**Dependency checksum validation failures:**
JMeter validates dependency checksums/PGP signatures. If validation fails:
```bash
gradle build -PchecksumIgnore           # Skip checksum validation (temporary)
gradle runGui -PchecksumIgnore          # Skip when launching GUI
```

For permanent checksum updates (after verifying dependencies):
```bash
gradle build -PchecksumUpdate           # Update checksum.xml for review
gradle build -PchecksumUpdateAll        # Update all checksums (insecure)
```

## High-Level Architecture

JMeter is organized as a modular load testing framework with a plugin-based architecture.

### Module Structure

```
src/core/        - Core interfaces and engine (TestElement, Sampler, Controller)
src/components/  - Standard components (assertions, timers, visualizers)
src/protocol/    - Protocol implementations (http, jdbc, ftp, jms, java, etc.)
src/functions/   - Built-in functions for dynamic data
src/jorphan/     - JMeter utility library (collections, HashTree)
src/dist/        - Distribution packaging
```

**Dependency flow:** Protocol modules → Components → Core → JOrphan

### Key Architectural Patterns

#### TestElement Pattern
All JMeter components extend from `AbstractTestElement` ([src/core/src/main/java/org/apache/jmeter/testelement/AbstractTestElement.java](src/core/src/main/java/org/apache/jmeter/testelement/AbstractTestElement.java)):
- Provides thread-safe property storage via `ReentrantReadWriteLock`
- Supports transient properties during test runs
- Integrates with `JMeterContext` for thread-local variables

#### TestBean Pattern (Automatic GUI Generation)
The `TestBean` marker interface enables automatic GUI generation:
- Implement `TestBean` interface ([src/core/src/main/java/org/apache/jmeter/testbeans/TestBean.java](src/core/src/main/java/org/apache/jmeter/testbeans/TestBean.java))
- Create `[Component]BeanInfo` extending `BeanInfoSupport`
- JMeter automatically generates GUI from bean properties—no custom GUI class needed

#### ServiceLoader Discovery
Components are discovered via Java's `ServiceLoader` mechanism:
- Service declarations in `META-INF/services/`:
  - `org.apache.jmeter.functions.Function` - Function implementations
  - `org.apache.jmeter.gui.action.Command` - GUI commands
  - `org.apache.jmeter.visualizers.backend.BackendListenerClient` - Backend listeners

#### Core Extension Points

**Samplers** - Generate load by sampling a protocol:
- Extend `AbstractSampler` or implement `Sampler` ([src/core/src/main/java/org/apache/jmeter/samplers/Sampler.java](src/core/src/main/java/org/apache/jmeter/samplers/Sampler.java))
- Create GUI class extending `AbstractSamplerGui`, or use TestBean pattern

**Functions** - Provide dynamic input to tests:
- Implement `Function` interface ([src/core/src/main/java/org/apache/jmeter/functions/Function.java](src/core/src/main/java/org/apache/jmeter/functions/Function.java))
- Annotate with `@JMeterService`
- Register in `META-INF/services/org.apache.jmeter.functions.Function`

**Controllers** - Control test flow:
- Implement `Controller` interface ([src/core/src/main/java/org/apache/jmeter/control/Controller.java](src/core/src/main/java/org/apache/jmeter/control/Controller.java))
- Provide `next()` method to return next sampler to execute

**Listeners** - Process sample results:
- Implement `SampleListener` interface ([src/core/src/main/java/org/apache/jmeter/samplers/SampleListener.java](src/core/src/main/java/org/apache/jmeter/samplers/SampleListener.java))
- Extend `AbstractListenerElement` for state management

**Assertions** - Validate sample results:
- Implement `Assertion` interface ([src/core/src/main/java/org/apache/jmeter/assertions/Assertion.java](src/core/src/main/java/org/apache/jmeter/assertions/Assertion.java))

**Config Elements** - Provide shared configuration:
- Extend `ConfigTestElement` ([src/core/src/main/java/org/apache/jmeter/config/ConfigTestElement.java](src/core/src/main/java/org/apache/jmeter/config/ConfigTestElement.java))

### Test Execution

- Test plans stored as `HashTree` structure ([src/jorphan/src/main/java/org/apache/jorphan/collections/HashTree.java](src/jorphan/src/main/java/org/apache/jorphan/collections/HashTree.java))
- `JMeterThread` ([src/core/src/main/java/org/apache/jmeter/threads/JMeterThread.java](src/core/src/main/java/org/apache/jmeter/threads/JMeterThread.java)) executes samplers via controller's `next()` method
- Each thread has its own `JMeterContext` and `JMeterVariables` for thread-safe execution
- `StandardJMeterEngine` ([src/core/src/main/java/org/apache/jmeter/engine/StandardJMeterEngine.java](src/core/src/main/java/org/apache/jmeter/engine/StandardJMeterEngine.java)) orchestrates test execution

### GUI Architecture

- GUI components implement `JMeterGUIComponent` ([src/core/src/main/java/org/apache/jmeter/gui/JMeterGUIComponent.java](src/core/src/main/java/org/apache/jmeter/gui/JMeterGUIComponent.java))
- Clear separation: TestElement (logic) vs JMeterGUIComponent (presentation)
- `MainFrame` is main window, `GuiPackage` manages global GUI state

## Running JMeter

After `./gradlew createDist`:
```bash
./bin/jmeter              # GUI mode (Unix)
./bin/jmeter.bat          # GUI mode (Windows)
./bin/jmeter -n           # Non-GUI mode (Unix)
./bin/jmeter-n.cmd        # Non-GUI mode (Windows)
```

## Development Guidelines

- All tests must pass before submitting: `./gradlew check`
- Use `./gradlew spotlessApply` to fix formatting before committing
- Discuss new features on dev mailing list before implementing
- 100% test coverage with JUnit required for new code
- Descriptive commit messages required
- See [CONTRIBUTING.md](CONTRIBUTING.md) for full contribution guidelines

## IDE Setup

**IntelliJ IDEA 2018.3.1+:**
- Open `build.gradle.kts` as project
- Enable "Create separate module per source set"

**Eclipse:**
- Run `./gradlew eclipse` to generate project files
- Import as "Existing Gradle Project"
- Install "Kotlin for Eclipse" plugin

## Documentation Location

- User documentation in `xdocs/` (XML format)
- Component reference: `xdocs/usermanual/component_reference.xml`
- Extension development: `xdocs/extending/`
- Building instructions: `xdocs/building.xml`

## Custom Extensions (二次开发插件)

This project contains 12 custom extension modules under `src/extension/`, migrated from JMeter 5.1.1.

### Module Map

| Module | JAR | Contents |
|--------|-----|----------|
| `src:extension:assertions` | jmeter-plugins-gitee-assertions.jar | JsonAutoAssertion, ValueAssertion, VariableAssertion |
| `src:extension:casutg` | jmeter-plugins-gitee-casutg.jar | Stepping/Ultimate/Concurrency/Arrivals Thread Groups + PerforAuto variants |
| `src:extension:config` | jmeter-plugins-gitee-config.jar | ExcelDataConfig |
| `src:extension:control` | jmeter-plugins-gitee-controller.jar | CaseController, LoopController, ParameterIncludeController, etc. |
| `src:extension:extractor` | jmeter-plugins-gitee-extractor.jar | ResponseAutoExtractor |
| `src:extension:gitee-functions` | jmeter-plugins-gitee-functions.jar | AESEncrypt, RSAEncrypt, ObjectVariable, TimePick, etc. |
| `src:extension:protocol-git` | jmeter-plugins-gitee-protocol-git.jar | Git Sampler (clone/commit/push/pull) |
| `src:extension:protocol-httpud` | jmeter-plugins-gitee-protocol-httpud.jar | HTTP User Defined Sampler + IncludeController |
| `src:extension:protocol-s3` | jmeter-plugins-gitee-protocol-s3.jar | S3 Sampler (upload/download/list/delete) |
| `src:extension:threads` | jmeter-plugins-gitee-threads.jar | 性能自动化线程组 |
| `src:extension:util` | jmeter-plugins-gitee-util.jar | CsvUtil, JMeterNewUtils |
| `src:extension:visualizers` | jmeter-plugins-gitee-visualizers.jar | InfluxDB Backend Listener |

### Module Dependencies

```
control → util, protocol-httpud
protocol-httpud → core, components, protocol.http
threads → util
casutg → util, threads, kg.apc:jmeter-plugins-cmn-jmeter
```

### Adding a New Extension Module

**packaging 命令会自动发现 `src/extension/` 下的模块**，新增模块只需完成 4 步注册：

1. **创建目录和 `build.gradle.kts`**：
   ```
   src/extension/new-module/
   ├── build.gradle.kts
   └── src/main/java/com/gitee/qa/jmeter/...
   ```

2. **注册到 `settings.gradle.kts`** — 在 include 块中添加：
   ```kotlin
   "src:extension:new-module",
   ```

3. **注册到 `build.gradle.kts`** — 在 `notPublishedProjects` 中添加（注意命名中的 `-` 转为驼峰）：
   ```kotlin
   projects.src.extension.newModule,
   ```

4. **注册到 `src/dist/build.gradle.kts`** — 在 `jars` 数组添加：
   ```kotlin
   ":src:extension:new-module",
   ```

完成后 `listPluginDeps` / `packagePlugins` / `deployModule` / `installToJmeter` / `createDist` 自动生效，无需修改打包逻辑。

### Extension Build Commands

**Building the full distribution (includes all 12 plugin JARs in lib/ext/):**
```bash
./gradlew createDist -PchecksumIgnore -PenableErrorprone=false
./gradlew runGui -PchecksumIgnore -PenableErrorprone=false
```

**Building a single extension module:**
```bash
./gradlew :src:extension:protocol-s3:jar -PchecksumIgnore -PenableErrorprone=false
```

**Quick compile check (no jar):**
```bash
./gradlew :src:extension:assertions:compileJava -PchecksumIgnore -PenableErrorprone=false
```

**Building all extension modules without full dist:**
```bash
# Each module individually
for mod in assertions config control extractor gitee-functions protocol-git protocol-httpud protocol-s3 threads util visualizers; do
  ./gradlew :src:extension:$mod:jar -PchecksumIgnore -PenableErrorprone=false
done
```

### Plugin Packaging Tasks

Four convenience tasks are defined in root `build.gradle.kts`:

| Task | Purpose |
|------|---------|
| `./gradlew listPluginDeps` | List all 12 plugin JARs and their 3rd-party dependencies |
| `./gradlew packagePlugins` | Sync all plugin JARs into `plugin-package/lib/ext/` (no version suffix) plus 3rd-party deps into `plugin-package/lib/`; jars that are no longer produced (excluded or upgraded deps) are removed on re-run |
| `./gradlew deployModule -Pmodule=<gradle path>` | Build and deploy only the named module(s), specified by **full Gradle project path** (`:src:extension:protocol-httpud`, `:src:protocol:http`, `:src:components`); leading colon optional; omit `-Pmodule` to deploy all |
| `./gradlew installToJmeter` | Install all plugin JARs + 3rd-party deps to every configured JMeter dir; missing deps are detected by **full file name** |

Deployment targets come from, in priority order: `-PtargetJmeter=<path>` > `build-local.properties` (`jmeter.install.dirs`, comma/semicolon separated, **forward slashes required**) > env var `JMETER_HOME`. With none configured the task warns and skips instead of failing, so `./gradlew tasks` keeps working. Each dir is validated via `bin/jmeter(.bat)`; invalid dirs are skipped individually. Files are placed by module kind: extensions → `lib/ext/`, `:src:launcher` → `bin/ApacheJMeter.jar`, `:src:jorphan`/`:src:bshclient` → `lib/`, other stock modules (e.g. `:src:components`, `:src:protocol:http`) → `lib/ext/ApacheJMeter_<name>.jar` (version suffix stripped).

Missing 3rd-party jars are detected by **full file name**, never by base name: distinct artifacts share base names (`annotations-2.21.1` from AWS SDK vs `annotations-24.1.0` from JetBrains; `xmlresolver-5.2.1` vs `xmlresolver-5.2.1-data`), so a base-name comparison silently drops one of them. `installToJmeter` never deletes jars: after a dependency upgrade the old version stays in `lib/` and the task logs a warning naming it. Delete it by hand — until then two versions of one library sit on the classpath in file-name order.

All four require the standard flags:
```bash
./gradlew packagePlugins -PchecksumIgnore -PenableErrorprone=false
./gradlew deployModule -Pmodule=":src:extension:protocol-httpud,:src:extension:control" -PchecksumIgnore -PenableErrorprone=false

./gradlew installToJmeter -PchecksumIgnore -PenableErrorprone=false
```

### New Third-Party Dependencies

These dependencies were added to `src/bom-thirdparty/build.gradle.kts` and are NOT in stock JMeter 5.6.3:

| Dependency | Used By |
|------------|---------|
| software.amazon.awssdk:s3, auth, regions, sdk-core | S3 Sampler |
| org.eclipse.jgit:org.eclipse.jgit | Git Sampler |
| com.github.mwiede:jsch | Git Sampler (SSH) |
| com.alibaba:easyexcel | Excel Data Config |
| org.skyscreamer:jsonassert | JSON Auto Assertion |
| commons-beanutils:commons-beanutils | Include Controller (with parameters) |
| org.apache.httpcomponents:httpasyncclient, httpcore-nio | InfluxDB Backend Listener |
| kg.apc:jmeter-plugins-cmn-jmeter | CASUTG Thread Groups (charting/GUI) |

**冗余/有害传递依赖已在源头 exclude（2026-12-08，勿恢复）**：

- `org.skyscreamer:jsonassert` 的传递依赖 `com.vaadin.external.google:android-json` —— 在 `src/extension/assertions/build.gradle.kts` 排除。它与 `org.json:json`（发行版里的 `json-20231013.jar`，由同一个模块声明引入；上游 JMeter 5.6.3 本身不含任何 org.json）同为 `org.json` 包，部署到 `lib/` 后按文件名排序 android-json 靠前会**遮蔽**新版 API（`keySet`/`getBigDecimal`/`toMap` 等）。排除后 jsonassert 使用该模块显式声明的 `org.json:json`（jsonassert 自身只带一个 `JSONString` 接口，不带实现），所以那行 `implementation("org.json:json")` 不能删；实测断言正常。
- `kg.apc:jmeter-plugins-cmn-jmeter` 的传递依赖 `kg.apc:jmeter-plugins-charts` —— 在 `src/extension/casutg/build.gradle.kts` 排除。charts 0.1 的 37 个类（36 个 `kg.apc.charting.*` + `kg/apc/jmeter/gui/CustomNumberRenderer`）在 cmn-jmeter 0.6 的 jar 中全部存在且逐类反汇编一致（其中 14 个字节相同），纯冗余。

exclude 随依赖图对三条路径同时生效：`installToJmeter`/`deployModule` 不再拷贝；`packagePlugins` 和 `createDist`（根目录 `lib/`）都是 Sync 任务，重跑后旧 jar 自动清掉；只有目标安装 `lib/` 里已拷过去的旧文件需手工删除（2026-12-08 已从交付目录 apache-jmeter-5.6.3 删除）。

**增删依赖或 exclude 后必须同步发行包清单**：`src/dist/src/dist/expected_release_jars.csv` 记录 `createDist` 应产出的外部 jar，`verifyReleaseDependencies` 挂在 `check` 上。SNAPSHOT 版本只打印差异，正式版本（`-Prelease`/`-Prc`）下 `./gradlew check` 会直接失败。执行 `./gradlew :src:dist:verifyReleaseDependencies -PupdateExpectedJars -PchecksumIgnore -PenableErrorprone=false`。

保留标准：属于扩展模块声明的依赖闭包、且类不与其他 jar 重复的，一律保留。其余新增 jar：`JavaEWAH`（jgit 读写带 bitmap 仓库必需）、`commons-csv`（easyexcel 读 .csv 路径）、`SparseBitSet`/`curvesapi`（POI 声明）、`ehcache`（easyexcel-core 声明；jgit 5.13.2 不含任何 ehcache 引用）、netty×10（awssdk `netty-nio-client` 异步 HTTP 客户端的依赖）、`eventstream`（awssdk `auth` 的依赖）。其中 netty、eventstream、ehcache 当前代码不触发：插件只用同步 `S3Client`，没有 `S3AsyncClient`。

### API Compatibility Notes (5.1.1 → 5.6.3)

When modifying extension code, be aware of these known incompatibilities from the 5.1.1 migration:

- **ErrorMetric**: 官方 5.6.3 只有 `getResponseCode()`/`getResponseMessage()`。二次开发已把 5.1.1 的 `rawResponseCode`/`responseBody`/`requestHeader`/`sampleData` 四个字段及 getter 恢复到 `src/components`，供 `InfluxdbBackendListenerClient` 写错误明细 tag。**部署时必须确保目标 `lib/ext/ApacheJMeter_components.jar` 是重新编译的版本**：用 `./gradlew deployModule -Pmodule=:src:components`（会构建并写入正确的 `lib/ext/ApacheJMeter_components.jar`）。注意 `packagePlugins`/`installToJmeter` **不会**更新 `lib/ext` 下的 stock jar（第三方依赖按 Gradle 组件标识判定，`ProjectComponentIdentifier` 会被排除，不会把项目构件误塞进 `lib/`）。否则运行时抛 `NoSuchMethodError`，且因 `Error` 不被 `catch(Exception)` 捕获会导致测试结束后 GUI 卡在"正在停止测试"。5.1.1 的 `hashCode` 追加这四个字段但 `equals` 不比较，违反契约，不要恢复。
- **ModuleController**: 二次开发补丁——`resolveReplacementSubTree()` 抛 `JMeterStopTestException` 的条件追加 `&& this.isEnabled()`（5.1.1 提交 `2cdebfa`）。上游 5.6.3 及 master 从未合入，**同步上游时极易丢失**。作用：非 GUI（`-n`）下 `runNonGui` 在裁剪禁用节点之前先 resolve 所有 `ReplaceableController`，禁用的坏 ModuleController 会终止整个测试（所有线程组不启动）；加上 guard 后它随禁用元素一起被跳过。回归测试未添加（避免新增测试夹具文件）。已知残留：guard 只查 MC 自身 enabled，启用的 MC 位于禁用父控制器下仍会终止；GUI 对"启用但目标坏"的 MC 会报线程组启动失败。改动位于 `ApacheJMeter_components.jar`，部署同上需手工替换。
- **JGit SSH**: `JschConfigSessionFactory` removed in JGit 5.13. Use custom `SshSessionFactory` with `JschRemoteSession` wrapper (see `GitSampler.java`).
- **HTTPAbstractImpl.sample()**: Method is `protected` in 5.6.3 and `sampleWithHTTPArguments()` does not exist (removed with the core modification). HTTPUDSampler calls it via reflection; config-element headers are injected by overriding `getHeaderManager()` instead. Removing the reflection would require a core visibility change.
  - 请求头注入的加固（2026-12-06）：`getHeaderManager()` 只在 `samplingDepth>0` 合并，一次外层采样内缓存 merged 结果；头名按 `toLowerCase(Locale.ROOT)` 去重但保留原始大小写；`Pattern` 提为 `static final`；`ensureHeaderContext()` 让 ASyncSample 克隆体能按 `VARIABLE_NAME` 重新解析配置。已删除冗余的 `setHeaderManager()` 覆写（父类 `setHeaderManager` 自调用 `getHeaderManager()` 在 depth=0 时安全）。
  - **请求头值不做 `@{p_name}` 替换**（2026-12-07 恢复 5.1.1 语义）：5.1.1 的 `sampleWithHTTPArguments` 把 `getHTTPHeaderArgumentsValueAsMap()` 的原值直接 `setHeader`/`setRequestProperty`，GUI 明确提示「请求头Tab页中的属性值暂不支持声明自定义参数」；只有基本 Tab 的 protocol/domain/port/method/path/contentEncoding/参数表/文件行支持替换。提交 `568a27e9b5` 曾在 `getHeaderManager()` 里误加 `replacePropertyValueWithArgument(entry.getValue())`，导致已声明参数在请求头里被悄悄替换、与界面提示矛盾，现已改回 `entry.getValue()` 原样发送，并删掉冗余的 `sample(Entry)` 请求头预校验循环（通用必传检查已覆盖）。GUI 提示与只读预览都不改动。
  - **已知残留（未修，需改 core 才能解决）**：`Connection`/`Cookie`/`Authorization`/`Content-Length` 由 HC4/Java 实现在 HeaderManager 循环之后设置或由 CookieManager/AuthManager 接管，仅靠 `getHeaderManager()` 覆盖做不到 5.1.1 `sampleWithHTTPArguments` 的"配置元件为准"语义；Java 实现 multipart 下 `HTTPUDSampler.getHTTPFiles()` 每次新建对象会让 `PostWriter` 取到 `getHeader()==null` 而 NPE（5.1.1 既有缺陷，默认 HttpClient4 不走该路径）。
- **ArgumentsPanel**: `getAddFromClipboardButton()`, `setReadOnly()` removed in 5.6。只读预览改用扩展模块内的 `ReadOnlyArgumentsPanel`（按组件树禁用表格/按钮，并在 `configure()` 之后再次调用，因为 `checkButtonsStatus()` 会重新启用按钮）；control 模块不依赖 protocol-httpud，Include 控制器「返回参数」表在 `ParameterIncludeControllerReturnValuePanel` 内自建等价遍历。`HTTPUDFileArgsPanel` 也补了 `setReadOnly()` 与 `configure(HTTPFileArg[])` 重载（后者让只读预览的文件行显示替换后的 `@{p_name}`，且行是副本、不会写回配置元件）。预览副本用 `HTTPFileArg(JMeterProperty...)` 构造，避免 `setPath()` 在 MIME 为空时触发 Tika 读盘卡住 EDT。
- **JMeterTreeModel**: `recursiveHashTree()` removed in 5.6.
- **JMeterUtils.getJmxName()**: Removed in 5.6.3. Use `FileServer.getFileServer().getScriptName()` instead.
- **CsvUtil**: Moved from `org.apache.jmeter.util` to `com.gitee.qa.jmeter.util` (was a core modification in 5.1.1).
- **TableEditor 从剪切板添加（2026-12-07）**: 二次开发补丁——`src/core` 的 `TableEditor.ClipListener` 原先把剪切板单元格的原始 `String` 直接传给所有列；`ValueAssertionTableElement.setEnable(Boolean)` 是第一个非 String 列（「启用?」复选框），`Functor` 缓存首次解析的 `setEnable(Boolean)` 后用 String 调用会抛 `IllegalArgumentException: argument type mismatch`，且 `JMeterError` 是 `Error` 不被 `catch(Exception)` 捕获，导致 EDT 崩溃。现改为 `fillRowFromClipboard()`，按 `model.getColumnClass(i)` 把 `Boolean` 列用 `Boolean.valueOf(text.trim())` 转换（同时 trim Windows CRLF 换行残留的 `\r`），并保留「多余列被忽略」的原有行为；回归测试见 `src/core/src/test/.../TestTableEditorClipboard.java`。**改动位于 `ApacheJMeter_core.jar`，上游 5.6.3 从未合入，同步上游时极易丢失**；部署必须用 `./gradlew deployModule -Pmodule=:src:core -PchecksumIgnore -PenableErrorprone=false`（`packagePlugins`/`installToJmeter` 只处理扩展模块，不会更新 stock jar）。Swing 复制表格时把 Boolean 单元格序列化为 `true`/`false` 文本，粘贴时按列类型转换即可。

### Required Build Flags

These flags are **always required** when building extension modules:

- `-PchecksumIgnore` — New third-party deps don't have checksums in JMeter's verification file. For CI, run `-PchecksumUpdate` once and commit the updated `checksum.xml`.
- `-PenableErrorprone=false` — Extension code triggers ErrorProne warnings (unused variables, etc.) that become errors due to `-Werror`. These are style issues in legacy code, not bugs.
