# 启用 GitHub Actions CI

CI 已启用，定义为 `.github/workflows/ci.yml`，本目录保留一份相同副本便于离线查阅或重新部署。

如需重新部署工作流（例如改用 classic PAT `repo` + `workflow` scope，或 write deploy key）：

```sh
mkdir -p .github/workflows
cp ci/workflows/ci.yml .github/workflows/ci.yml
git add .github/workflows/ci.yml
git commit -m "ci: enable GitHub Actions workflow"
git push
```

该工作流在 Ubuntu 上下载最小 Android 构建工具链，运行 `bash build.sh`，并上传 `dist/SmartNetworkBoost.apk` 与 `dist/smartnetworkboost-root.zip` 作为构建产物。
