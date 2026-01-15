# AR 相机黑屏问题排查指南

## 问题现象
在真机上启动 AR 功能时，屏幕显示黑色，无法看到相机画面。

---

## 排查步骤

### 1. 检查相机权限 ⭐⭐⭐⭐⭐
**最常见原因！**

#### 症状
- 应用启动后立即黑屏
- Logcat 显示 `SecurityException` 或 `Camera permission denied`

#### 解决方法
1. **首次启动**：应用会弹出权限请求，必须点击"允许"
2. **已拒绝权限**：
   ```
   设置 → 应用 → RealityLink → 权限 → 相机 → 启用
   ```
3. **验证权限**：
   ```kotlin
   // 在 Logcat 中搜索：
   "ARViewActivity" + "permission"
   ```

---

### 2. 检查 ARCore 安装 ⭐⭐⭐⭐
**真机必须安装 ARCore 服务！**

#### 症状
- 屏幕顶部显示 "ARCore 未安装" 或 "ARCore 版本过旧"
- Logcat 显示 `UnavailableArcoreNotInstalledException`

#### 解决方法
1. **Google Play 安装**（推荐）：
   - 打开 Google Play Store
   - 搜索 "Google Play Services for AR"
   - 安装/更新到最新版本（1.31.0+）

2. **手动下载**（国内用户）：
   - 访问 https://developers.google.com/ar/develop/downloads
   - 下载对应架构的 APK（arm64-v8a / armeabi-v7a）
   - 使用 ADB 安装：
     ```bash
     adb install Google_Play_Services_for_AR.apk
     ```

3. **验证安装**：
   ```bash
   adb shell pm list packages | grep -i "ar.core"
   # 应该看到：package:com.google.ar.core
   ```

---

### 3. 检查设备兼容性 ⭐⭐⭐⭐
**并非所有 Android 手机都支持 ARCore！**

#### 症状
- 屏幕显示 "设备不兼容 ARCore"
- Logcat 显示 `UnavailableDeviceNotCompatibleException`

#### 解决方法
1. **查看官方兼容列表**：
   - https://developers.google.com/ar/devices
   - 搜索你的手机型号

2. **支持的设备品牌**（部分）：
   - ✅ Google Pixel 全系列
   - ✅ Samsung Galaxy S/Note 系列（S8+）
   - ✅ 华为 P/Mate 系列（需完整 Google 服务）
   - ✅ 小米旗舰系列（Mi 8+）
   - ✅ OPPO/vivo 旗舰系列
   - ❌ 大部分低端机/千元机

3. **国产手机特殊情况**：
   - 需要安装完整的 Google 服务框架（GMS）
   - 部分厂商定制系统可能阻止 ARCore

---

### 4. 查看 Logcat 日志 ⭐⭐⭐⭐⭐
**最准确的诊断方式！**

#### 操作步骤
1. **Android Studio → Logcat**
2. **过滤关键词**：
   ```
   ARViewActivity | ARGaussianView | ARCore | BackgroundRenderer
   ```

#### 常见错误及解决方案

| 日志内容 | 原因 | 解决方案 |
|---------|------|---------|
| `Camera permission denied` | 相机权限未授予 | 设置中启用权限 |
| `ARCore not installed` | ARCore 未安装 | 安装 Google Play Services for AR |
| `Device not compatible` | 设备不支持 ARCore | 更换支持的设备 |
| `ARCore 版本过旧` | ARCore 版本太低 | 更新 ARCore |
| `Session 初始化失败` | ARCore 服务异常 | 重启 ARCore 服务（见步骤 5） |
| `顶点/片段着色器编译失败` | OpenGL 扩展不支持 | 已修复，使用 ES 2.0 扩展 |
| `SessionPausedException` | Session 暂停（正常） | 无需处理，用户退出或初始化中 |
| `相机追踪状态: PAUSED` | 环境光线不足 | 改善光照条件并移动手机 |

---

### 5. 重启 ARCore 服务 ⭐⭐⭐
**解决 ARCore 服务卡死问题**

#### 症状
- ARCore 已安装，但初始化失败
- Logcat 显示 `Session 初始化失败`

#### 解决方法
```
1. 设置 → 应用 → Google Play Services for AR
2. 强行停止
3. 清除缓存（不要清除数据）
4. 重新打开 RealityLink
```

---

### 6. 检查 OpenGL 渲染 ⭐⭐
**排查渲染管线问题**

#### 症状
- 权限正常，ARCore 正常，但仍然黑屏
- Logcat 显示 `BackgroundRenderer` 错误

#### Logcat 关键日志
查找以下日志：
```
✅ 正常流程：
  "开始初始化 ARCore Session"
  "ARCore Session 初始化成功"
  "onSurfaceCreated - 初始化 OpenGL"
  "背景渲染器初始化成功"
  "ARCore 相机纹理配置成功"
  "恢复 ARCore tracking"

❌ 异常情况：
  "背景渲染器初始化失败"
  "顶点/片段着色器编译失败"
  "配置相机纹理失败"
```

#### 解决方法
1. **GPU 驱动问题**：
   - 重启手机
   - 更新系统到最新版本

2. **OpenGL ES 版本**：
   - 检查设备是否支持 OpenGL ES 3.0+
   - 大部分 2016 年后的手机都支持

---

### 7. 检查环境光照 ⭐
**ARCore 需要足够的光线来追踪**

#### 症状
- 屏幕黑色或灰色
- Logcat 显示 `相机追踪状态: PAUSED` 或 `NOT_TRACKING`

#### 解决方法
- 确保室内光线充足
- 避免在纯黑暗环境中测试
- 对着有纹理/特征的物体（不要对着白墙）

---

## 快速测试代码

在 ARViewActivity 中添加调试按钮：

```kotlin
// 在 onCreate 中添加测试按钮
val testButton = Button(this).apply {
    text = "测试相机"
    setOnClickListener {
        val camManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            val cameraId = camManager.cameraIdList[0]
            Toast.makeText(this@ARViewActivity, "相机 $cameraId 可用", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this@ARViewActivity, "相机不可用: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
root.addView(testButton)
```

---

## 常见机型特殊问题

### 华为/荣耀
- ⚠️ 需要安装完整 GMS（Google 移动服务）
- ⚠️ HMS（华为移动服务）机型不支持 ARCore
- 解决：使用 2019 年前发布的带 GMS 的机型

### 小米
- ⚠️ MIUI 安全中心可能阻止相机权限
- 解决：设置 → 应用设置 → 权限管理 → 相机 → RealityLink → 始终允许

### OPPO/vivo
- ⚠️ ColorOS/FuntouchOS 需要额外授予"后台弹出界面"权限
- 解决：设置 → 权限管理 → RealityLink → 后台弹出界面 → 允许

### 三星
- ✅ 兼容性最好，S8 及以上机型通常无问题

---

## 终极解决方案

如果以上所有方法都无效：

1. **使用测试设备**：
   - Google Pixel 3/4/5/6/7（官方测试设备）
   - Samsung Galaxy S21+

2. **Android 模拟器测试 UI**（不测试 AR 功能）：
   - 创建 Pixel 5 模拟器
   - 系统镜像选择 **Google APIs**（不是 Google Play）
   - 在 MainActivity 中跳过 AR 路径

3. **联系我**：
   - 提供完整的 Logcat 日志
   - 说明手机型号和 Android 版本

---

## 调试命令速查

```bash
# 检查相机权限
adb shell dumpsys package com.realitylink | grep -i camera

# 检查 ARCore 安装
adb shell pm list packages | grep ar.core

# 检查 ARCore 版本
adb shell dumpsys package com.google.ar.core | grep versionName

# 实时查看日志
adb logcat -s ARViewActivity:* ARGaussianView:* BackgroundRenderer:*

# 清除应用数据重新测试
adb shell pm clear com.realitylink
```

---

## 附录：完整日志示例

### ✅ 正常启动日志
```
D/ARViewActivity: onCreate
D/ARGaussianView: 开始初始化 ARCore Session
I/ARGaussianView: ARCore Session 初始化成功
D/ARGaussianRenderer: onSurfaceCreated - 初始化 OpenGL
D/BackgroundRenderer: 开始创建相机背景渲染器
D/BackgroundRenderer: 创建外部纹理成功，ID: 1
D/BackgroundRenderer: Shader 程序编译成功，ID: 2
I/BackgroundRenderer: 背景渲染器初始化完成
I/ARGaussianRenderer: 背景渲染器初始化成功
D/ARGaussianRenderer: onSurfaceChanged - 分辨率: 1080x2400
I/ARGaussianRenderer: ARCore 相机纹理配置成功，texture ID: 1
D/ARGaussianView: 恢复 ARCore tracking
I/ARGaussianView: ARCore tracking 已恢复
```

### ❌ 权限问题日志
```
E/ARViewActivity: Camera permission denied
    at com.google.ar.core.Session.<init>
    ...
```

### ❌ ARCore 未安装日志
```
E/ARViewActivity: ARCore not installed
    UnavailableArcoreNotInstalledException
```

---

**如果问题仍未解决，请将完整 Logcat 日志发给我！**
