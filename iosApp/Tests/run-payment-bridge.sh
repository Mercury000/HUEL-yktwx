set -euo pipefail
cd "$(dirname "$0")/.."
output=$(mktemp -d)
trap 'rm -rf "$output"' EXIT
for module in UIKit CaiXiaoTongShared; do
  xcrun swiftc -swift-version 5 -parse-as-library -module-name "$module" -emit-module \
    -emit-module-path "$output/$module.swiftmodule" -emit-object "Tests/$module.swift" -o "$output/$module.o"
done
xcrun swiftc -swift-version 5 -I "$output" "$output/UIKit.o" "$output/CaiXiaoTongShared.o" \
  Sources/PaymentBridge.swift Tests/PaymentBridgeTests.swift -o "$output/PaymentBridgeTests"
"$output/PaymentBridgeTests"
