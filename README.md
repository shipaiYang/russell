# russell

一个 IntelliJ IDEA 快捷工具插件，当前已实现：

- 在项目树中右键文件夹，显示“新建目录联接”
- 输入目标地址和软链名称后，在所选目录下创建目录联接

## 本地运行

```powershell
.\gradlew.bat runIde
```

## 本地打包

```powershell
.\gradlew.bat buildPlugin
```

## 使用说明

1. 在 IntelliJ IDEA 项目树中选中一个本地文件夹
2. 右键选择“新建目录联接”
3. 输入：
   - 目标地址：要链接到的文件或文件夹绝对路径
   - 软链名称：将在当前选中目录下创建的名称
4. 点击“创建”

## 注意

- 当前实现要求目标地址已存在

