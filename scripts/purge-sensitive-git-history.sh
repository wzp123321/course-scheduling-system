#!/usr/bin/env bash
# 清理 Git 历史中曾提交的数据库备份 / 线上导出种子（含真实教师口令哈希、手机号、openid 等）。
# 前置：pip install git-filter-repo（或 brew install git-filter-repo）；工作区已提交/暂存无未保存改动。
# 执行后会重写全部历史并删除 origin 远端别名，需要手动重新添加远端并强推：
#   git remote add origin <repo-url>
#   git push --force --all && git push --force --tags
# 注意：强推前先备份仓库（cp -r 或 git bundle create backup.bundle --all）。
set -euo pipefail

cd "$(dirname "$0")/.."

if ! command -v git-filter-repo >/dev/null 2>&1 && ! python -c "import git_filter_repo" >/dev/null 2>&1; then
  echo "未找到 git-filter-repo，请先安装：pip install git-filter-repo" >&2
  exit 1
fi

PATHS=(
  ".workbuddy/backups/"
  "deploy/seed/"
)

ARGS=()
for p in "${PATHS[@]}"; do
  ARGS+=(--path "$p" --invert-paths)
done

git filter-repo --force "${ARGS[@]}" --replace-refs delete-no-add

echo "历史已清理。请重新添加远端并强推，随后立即重置已暴露的教师密码、轮换 APP_JWT_SECRET、重绑微信。"
