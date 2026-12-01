#!/usr/bin/env bash
# docs/INDEX.md와 실제 docs/ 문서 목록이 맞는지 확인한다.
# - docs/ 아래 .md 문서가 INDEX에 빠져 있으면 실패
# - INDEX에 적힌 경로의 파일이 없으면 실패 (이름 변경·삭제 후 INDEX를 안 고친 경우)
# 로컬 실행: bash .github/scripts/check-docs-index.sh
set -euo pipefail

INDEX="docs/INDEX.md"
failed=0

if [[ ! -f "$INDEX" ]]; then
  echo "::error::$INDEX 파일이 없습니다."
  exit 1
fi

while IFS= read -r -d '' doc; do
  doc="${doc#./}"
  if ! grep -qF -- "path: $doc" "$INDEX"; then
    echo "::error file=$doc::$INDEX에 등록되지 않은 문서입니다. 같은 PR에서 INDEX에 추가하세요."
    failed=1
  fi
done < <(find docs -type f -name '*.md' ! -path "$INDEX" -print0)

while IFS= read -r path; do
  if [[ ! -f "$path" ]]; then
    echo "::error file=$INDEX::INDEX에 적힌 문서가 없습니다: $path"
    failed=1
  fi
done < <(sed -nE 's/^- path: (.+)$/\1/p' "$INDEX" | sed 's/[[:space:]]*$//')

if [[ $failed -eq 0 ]]; then
  echo "docs/INDEX.md 확인 완료"
fi
exit $failed
