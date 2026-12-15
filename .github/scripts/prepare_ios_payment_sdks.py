import hashlib
import io
from pathlib import Path, PurePosixPath
import shutil
import urllib.parse
import urllib.request
import zipfile


ROOT = Path(__file__).resolve().parents[2]
DESTINATION = ROOT / 'iosApp' / 'Vendor'
PACKAGES = (
    (
        'AlipaySDK-iOS', '15.8.30',
        'https://mdn.alipayobjects.com/mobilecashier_res/afts/file/lEoLQ64WOGAAAAAAAAAAAAAADnW6AQBr',
        '9391ce3555c86321d19a67eaf6b8a04702582476a90e19e3b75e141a33d98e70',
        ('AlipaySDK.xcframework', 'AlipaySDK.bundle'),
    ),
    (
        'UPPaymentControlMini', '3.6.2',
        'https://open.unionpay.com/upload/download/云闪付APP支付开发包（ios）3.6.2（20250911）.zip',
        '676e5bc5b291c5678a92c46351da156ce9325696a5de6a2f77a8691be8953a56',
        ('UPPaymentControlMini.xcframework',),
    ),
)


def install_package(name, version, url, expected_digest, components):
    request = urllib.request.Request(urllib.parse.quote(url, safe=':/%'), headers={'User-Agent': 'CaiXiaoTong-build'})
    with urllib.request.urlopen(request, timeout=120) as response:
        payload = response.read()
    if hashlib.sha256(payload).hexdigest() != expected_digest:
        raise ValueError(f'{name} {version}: SHA256 mismatch')
    with zipfile.ZipFile(io.BytesIO(payload)) as archive:
        for component in components:
            entries = []
            for entry in archive.infolist():
                parts = PurePosixPath(entry.filename).parts
                if '__MACOSX' in parts or component not in parts:
                    continue
                relative = PurePosixPath(*parts[parts.index(component):])
                if '..' in relative.parts or relative.is_absolute():
                    raise ValueError(f'{name}: invalid archive path')
                entries.append((entry, relative))
            if not entries:
                raise ValueError(f'{name}: missing {component}')
            for entry, relative in entries:
                target = DESTINATION.joinpath(*relative.parts)
                target.resolve().relative_to(DESTINATION.resolve())
                if entry.is_dir():
                    target.mkdir(parents=True, exist_ok=True)
                else:
                    target.parent.mkdir(parents=True, exist_ok=True)
                    with archive.open(entry) as source, target.open('wb') as output:
                        shutil.copyfileobj(source, output)
    print(f'{name} {version}: SHA256 verified, installed')


if __name__ == '__main__':
    for package in PACKAGES:
        install_package(*package)
