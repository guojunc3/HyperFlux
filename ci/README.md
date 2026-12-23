# 启用 GitHub Actions CI

当前仓库的 CI 定义保存在 `ci/workflows/ci.yml`，尚未放入 `.github/workflows/`：发布时使用的 fine-grained PAT 缺少 `workflow` 权限，GitHub 拒绝了包含 `.github/workflows/ci.yml` 的推送。

启用方式（使用具备 workflow 权限的账号/SSH key 或 classic PAT `repo` + `workflow` scope）：

```sh
mkdir -p .github/workflows
cp ci/workflows/ci.yml .github/workflows/ci.yml
git add .github/workflows/ci.yml
git commit -m "ci: enable GitHub Actions workflow"
git push
```

该工作流在 Ubuntu 上下载最小 Android 构建工具链，运行 `bash build.sh`，并上传 `dist/SmartNetworkBoost.apk` 与 `dist/smartnetworkboost-root.zip` 作为构建产物。
