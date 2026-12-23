#!/bin/bash
source ./set-env.sh

# Only the module of this build goes into artifacts/: the harness installs every jar it finds there.
mkdir -p ./artifacts
find ./artifacts -maxdepth 1 -name '*-SNAPSHOT.jar' -delete
if [[ -e ../target ]]; then
  cp -R ../target/*-SNAPSHOT.jar ./artifacts/
fi

version=$(node -p "require('./package.json').devDependencies['@jahia/cypress']")
echo Using @jahia/cypress@$version...
npx --yes --package @jahia/cypress@$version ci.build
