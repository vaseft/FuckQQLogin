# FuckQQLogin

**不装 QQ，也能用 TIM 完成腾讯系游戏的「QQ 登录」。**

腾讯游戏的 QQ 登录只认 `com.tencent.mobileqq`，装了 TIM 也判未安装、弹「去下载 QQ」。
本模块在游戏进程里让 QQ「看起来已安装」，再把 QQ OpenSDK 的 SSO 请求改道到 TIM。

---

## 用法（三步）

1. 装 `FuckQQLogin-v1.5.apk`，在 LSPosed 里**启用模块**。
2. **作用域**：模块已内置腾讯游戏列表，默认帮你勾好；没列的（或在别的手机上）自己手动勾选目标游戏。
3. 强行停止游戏 → 重开 → 点「QQ 登录」，会直接拉起 TIM 授权。

> 只需要 LSPosed（或 EdXposed）+ 已登录的 TIM。**QQ 可以彻底不装。**

## v1.2：新增 SDK 层兜底（修「识别不到 QQ」）

有些游戏（典型是 MSDK 系，如《饥困荒野》`com.tencent.dontstarve`）光靠 PackageManager 伪装不够，
SDK 自己还有一串旁路判断。v1.2 直接把这些结论钉成 true：

| 判定点 | 处理 |
| --- | --- |
| `com.tencent.open.utils.SystemUtils.isQQInstalled` | → true |
| `…SystemUtils.isAgentActivityExist / isTargetActivityExist` | → true |
| `…SystemUtils.compareQQVersion` | → true |
| `…SystemUtils.isQQBranchInstalled` | → true |
| `com.tencent.tauth.Tencent.isQQInstalled / isSupportSSOLogin / checkActivityAvailable` | → true |
| `com.tencent.mobileqq.openpay.api.a.isMobileQQInstalled` | → true |
| MSDK `isAppInstalled(String)`（MSDKDeviceInfo / MSDKTools / CommonTools / JsProcessor / DeviceUtil） | 参数是 QQ/TIM 包名时 → true |
| `getAppVersionName / queryQQAppVersion` | 问 QQ 就答 `9.3.90`（17090） |

这些 hook 按「类名 + 方法名」挂，类不存在就静默跳过，不影响别的游戏。
注意 OpenSDK 内部有 PackageInfo 缓存（`clearPackageInfoCache`），缓存里存了「未安装」时
PackageManager 伪装就失效了——这正是加 SDK 层的原因。

## 适配的 TIM 版本

| TIM | versionCode | 状态 |
| --- | --- | --- |
| 4.1.0 | 4050 | ✅ 已按其 Manifest 逐项对齐（`AgentActivity` / `JumpActivity` / `:openSdk` 进程） |
| 其它版本 | — | 模块只依赖**类名**，不依赖版本号，理论通用；未逐一实测 |

游戏侧要求 QQ 版本时，模块统一伪装成 QQ **9.3.90（versionCode 17090）**——因为 TIM 的 versionCode 只有 4050，不伪装会被判「QQ 版本过低」。

系统要求：Android 8.1+（LSPosed 自身的下限）。

## 它到底改了什么

- **包伪装**：hook `ApplicationPackageManager` 的 `getPackageInfo / getApplicationInfo / getActivityInfo / getPackageUid / getInstalledPackages / getInstalledApplications / resolveActivity / queryIntentActivities`。查 QQ 时返回 TIM 包信息的深拷贝，包名改回 `com.tencent.mobileqq`、版本号改成 QQ 的。
- **意图改道**：hook `ContextImpl.startActivity / startActivityForResult / startService / bindService`、`Instrumentation.execStartActivity`、`PendingIntent.getActivity / getService`。指向 QQ 的 Intent 改指 `com.tencent.tim` 的同名组件；同名组件不存在时回退 `com.tencent.open.agent.AgentActivity` → `com.tencent.mobileqq.activity.JumpActivity`，并校验 `exported`。
- 不注入 QQ / TIM 自身，不碰系统应用。

## v1.5：堵住两条真正的死路

实测日志显示 `getAgentActivityIntent` 一次都没被调用，说明 SSO 在更早的地方就被跳过了。两条路都堵上：

**1. 服务端开关 `C_LoginWeb`**
`AuthAgent.doLogin` 里：
```java
boolean z4 = OpenConfig.getInstance(activity, appId).getBoolean("C_LoginWeb");
if (!z3 && !z4 && a(...)) { ...SSO... }
```
`C_LoginWeb=true` 时**根本不尝试 SSO**，直接弹网页授权 → 表现就是「QQ 渠道登录失败」。v1.5 强制它返回 false。

**2. 发起入口 `startAssitActivity` 家族**
SSO 的真正发起是 `BaseApi.startAssitActivity()`，它把 QQ 的 Intent 包进游戏自己的 `AssistActivity` 再转发。
v1.5 直接钩这两个方法（`startAssitActivity` / `startAssistActivity` 全部重载），在参数上换成 TIM。

**3. 分支探针**：`Tencent.login` / `AuthAgent.doLogin` / `AuthDialog` / `getAgentActivityIntent` 全部留痕，
日志里能直接看到它走的是 SSO 还是网页。

## v1.4：直接改 OpenSDK 的 SSO 目标

查出 QOpenSDK 不是直接发 QQ 的 Intent，而是先包进游戏自己的 `AssistActivity` 再转发：

```
BaseApi.startAssitActivity() → AssistActivity(游戏) → 转发 QQ AgentActivity
```

拦"发出"那一步容易漏（v1.0~v1.3 就是这么漏的）。v1.4 改成在 SDK 拼目标组件的地方动手：

- hook `BaseApi.getAgentActivityIntent()` / `getTargetActivityIntent()`，把返回的 QQ 组件直接换成 TIM
- 同时补 `Activity.startActivity / startActivityForResult` 两个入口的钩子
- 每个进程前 40 次 Activity 启动都打 `TRACE`（含 action/component/extras 摘要），用来定位漏网的启动路径
- 日志同时写 LSPosed logcat 和文件；sdcard 根目录不可写时自动退到游戏自己的外部目录

## v1.3：QQ 渠道登录失败怎么定因

「检测到 QQ 已安装」之后仍可能卡在 SSO 授权，v1.3 把过程记成文件：

`/sdcard/FuckQQLogin/sso.log`（写不进去时会退到 `/sdcard/Android/data/<游戏包名>/files/FuckQQLogin/sso.log`）

```
REQ  startActivity | act=… cmp=com.tencent.mobileqq/com.tencent.open.agent.AgentActivity … extras{…}
AAR  MainActivity req=10100 res=0 | act=… extras{key_response={"ret":100044,"msg":"…"}}
```

- `REQ` 是发出去的授权请求（改道前）
- `AAR` 是回来的回执，`key_response` 里就是 `ret` / `msg`，失败原因看这两个字段
- 没有 `AAR` → 请求根本没回来（TIM 没响应 / 进程被杀 / 改道失败）
- 有 `AAR` 且 `ret != 0` → TIM 明确拒绝，`msg` 会写清楚（未授权 appid、用户取消、协议太旧等）

配置 `/sdcard/FuckQQLogin/config.properties`：

```properties
force_sso=true    # false = 不再强制 SSO（让 OpenSDK 自己判断）
file_log=true     # 关掉就不写 sso.log
hide_qq=false     # true = 彻底隐藏 QQ，OpenSDK 退回网页登录（TIM SSO 实在不通时的兜底）
```

## 不生效怎么查（v1.2 新增关键字）

```
inject -> com.tencent.dontstarve (com.tencent.dontstarve)   ← 注入成功
class present: com.tencent.open.utils.SystemUtils          ← 该游戏的 SDK 类在
sdk spoof hooks = 16                                       ← SDK 层挂上了几个
spoof isQQInstalled -> true                                ← 判定被钉成已安装
```

- 没有 `inject` → LSPosed 作用域没勾这个游戏
- 有 `inject` 但没有 `sdk spoof hooks` → 模块装的是旧版（v1.0/v1.1），装 v1.2
- 有 `spoof isQQInstalled -> true` 但还是进不去 → 是签名校验或服务端策略，需要看具体报错

## 排障

LSPosed → 日志 → 搜索 `TIMQQLogin`：

```
inject -> <游戏包名> (…)            ← 注入成功
TIM installed = true               ← 找到 TIM
TIM entry com.tencent.open.agent.AgentActivity exported=true   ← 授权入口在
execStartActivity -> ComponentName{com.tencent.tim/…}          ← 成功改道
```

- 日志里没有 `inject`：作用域没勾这个游戏。
- 有 `inject` 但没有 `TIM installed = true`：TIM 没装或没登录。
- 有 `TIM has no activity for …`：该游戏用了 TIM 里没有的类，把类名贴进 issue。

## 已知限制

- 登录方式由**服务端**下发的游戏，客户端改道能让按钮和拉起走通，服务端是否放行看具体游戏。
- 极少数 SDK 会比对 QQ 的**签名摘要**（模块给的是 TIM 的签名），这类需要先把期望值查出来。
- 纯网页（H5）完成登录的游戏无效。

## 自己编译

不需要 Android Studio：`javac + d8 + aapt2 + apksigner`。

```bash
ANDROID_JAR=/path/to/android.jar D8_JAR=/path/to/r8.jar ./build.sh
```

产出 `FuckQQLogin-v1.1.apk`。

## 许可

MIT
