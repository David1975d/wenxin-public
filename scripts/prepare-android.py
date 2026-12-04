"""Fetch pinned build inputs. Does not install SDK packages or accept licenses."""
import hashlib
import json
import pathlib
import re
import shutil
import sqlite3
from contextlib import closing
import subprocess
import unicodedata
import urllib.request
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
CACHE = ROOT / '.build-cache'
DOWNLOADS = CACHE / 'downloads'
TOOLS_NAME = 'commandlinetools-win-15859902_latest.zip'
TOOLS_SHA = '90ae805d20434428bffcb699c290860f19bb5f66a67e6b330067e3de801fb04a'
APK_NAME = 'com.osfans.trime-v3.3.12-0-ge09ac711-arm64-v8a-release.apk'
APK_SHA = 'c727d509cbae8ba6a6b3616f57ea299d46bb13072812342811d03aea0bc3cb98'
APK_URL = 'https://github.com/osfans/trime/releases/download/v3.3.12/' + APK_NAME
JDK_NAME = 'OpenJDK25U-jdk_x64_windows_hotspot_25.0.5_8.zip'
JDK_URL = 'https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5%2B8/' + JDK_NAME
JDK_SHA = '636bdc13dc649ddc7d5921c5c7d23cca6e44fd19d662b45cc9c02135a6c96c42'
PREDICT_DB_URL = 'https://github.com/rime/librime-predict/releases/download/data-1.0/predict.db'
PREDICT_DB_SHA = '2a5a2b7c77f8f3d7c0836dfc8fd8b791ac2574d8bd93a3a2baaae1ee4861f5be'


def digest(path):
    with path.open('rb') as handle:
        return hashlib.file_digest(handle, 'sha256').hexdigest()


def fetch(name, url, expected):
    DOWNLOADS.mkdir(parents=True, exist_ok=True)
    path = DOWNLOADS / name
    if path.exists() and digest(path) == expected:
        return path
    part = path.with_suffix(path.suffix + '.part')
    with urllib.request.urlopen(url, timeout=60) as response, part.open('wb') as output:
        while block := response.read(1024 * 1024):
            output.write(block)
    if digest(part) != expected:
        raise ValueError(f'Checksum mismatch: {name}; file was not installed')
    part.replace(path)
    return path


def prepare():
    jdk = fetch(JDK_NAME, JDK_URL, JDK_SHA)
    jdk_dir = CACHE / 'jdk'
    if not (jdk_dir / 'jdk-25.0.5+8/bin/jlink.exe').is_file():
        jdk_dir.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(jdk) as archive:
            for name in archive.namelist():
                if not (jdk_dir / name).resolve().is_relative_to(jdk_dir.resolve()):
                    raise ValueError('Unsafe JDK archive path')
            archive.extractall(jdk_dir)
    if not (jdk_dir / 'jdk-25.0.5+8/bin/jlink.exe').is_file():
        raise ValueError('Full JDK is missing jlink')
    tools = fetch(TOOLS_NAME, 'https://dl.google.com/android/repository/' + TOOLS_NAME, TOOLS_SHA)
    destination = CACHE / 'android-sdk/cmdline-tools/latest'
    destination.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(tools) as archive:
        for member in archive.infolist():
            name = member.filename.removeprefix('cmdline-tools/')
            if not name or member.is_dir():
                continue
            target = (destination / name).resolve()
            if not target.is_relative_to(destination.resolve()):
                raise ValueError('Unsafe SDK archive path')
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(archive.read(member))

    apk = fetch(APK_NAME, APK_URL, APK_SHA)
    destination = ROOT / 'wenxin-android/app/prebuilt'
    destination.mkdir(parents=True, exist_ok=True)
    libraries = {}
    with zipfile.ZipFile(apk) as archive:
        for name in archive.namelist():
            if name.startswith('lib/arm64-v8a/') and name.endswith('.so'):
                target = destination / 'arm64-v8a' / pathlib.Path(name).name
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(archive.read(name))
                libraries[name] = digest(target)
    if not libraries:
        raise ValueError('Pinned release has no ARM64 libraries')
    manifest = {
        'release': 'https://github.com/osfans/trime/releases/tag/v3.3.12',
        'tag': 'v3.3.12',
        'upstreamCommit': 'e09ac7114fa067904ed358e82d499516cb423ff4',
        'asset': APK_NAME,
        'url': APK_URL,
        'sha256': APK_SHA,
        'abi': 'arm64-v8a',
        'libraries': libraries,
    }
    (destination / 'PROVENANCE.json').write_text(json.dumps(manifest, indent=2), encoding='utf-8')
    print('Verified SDK tools and matching upstream ARM64 engine. SDK package installation is separate.')



INPUT_SOURCES = {
    'rime/rime-double-pinyin': ('01a13287cbd27819be1c34fa1ddc1b3643d5001b', {
        'double_pinyin.schema.yaml': '763430a99d0cd693805766b49d60b9092bc2af0ca26eb107f1d044566ce765d3',
        'double_pinyin_flypy.schema.yaml': '6b522a7e9cb743474287a14678597460bd124369f32573dd63e8f04e7c41d4b9',
        'LICENSE': '8ceb4b9ee5adedde47b31e975c1d90c73ad27b6b165a1dcd80c7c545eb65b903',
    }),
    'rime/rime-wubi': ('152a0d3f3efe40cae216d1e3b338242446848d07', {
        'wubi86.dict.yaml': 'f833d86b72341fe82e069a425b6625f29ef85f1bc0f34f6fb7975fe514888b5a',
        'wubi86.schema.yaml': 'cdb5aac1a9aa071552d5fdffdfe5a6618b429b19358b8b1e003130e835d5a166',
        'LICENSE': 'da7eabb7bafdf7d3ae5e9f223aa5bdc1eece45ac569dc21b3b037520b4464768',
    }),
    'hermitdave/FrequencyWords': ('525f9b560de45753a5ea01069454e72e9aa541c6', {
        'content/2018/en/en_50k.txt': '5351ff405b1126ef555791dd4d9798a48e3e9a501a9fc481a9da957752cfb458',
        'content/2018/fr/fr_50k.txt': 'f81f7c570b6433764da99aa30f4dfb08d81c5926301377b709af23a13b1f9596',
        'content/2018/es/es_50k.txt': 'dcff3ad4316192f4dc4ff7d26e637c6ff314ef1ca0f3f720c5649018a71056c0',
        'LICENSE': 'e08d916cc953f85f7dfa0df530f6d7931f14ce804d053602662d8649b5fac829',
    }),
}


def prepare_input_assets(output):
    shared = output / 'shared'
    licenses = output / 'input-licenses'
    licenses.mkdir()
    for repo, (revision, files) in INPUT_SOURCES.items():
        project = repo.split('/')[-1]
        for name, sha in files.items():
            base = pathlib.PurePosixPath(name).name
            path = fetch(f'{project}-{base}', f'https://raw.githubusercontent.com/{repo}/{revision}/{name}', sha)
            if base == 'LICENSE':
                shutil.copyfile(path, licenses / f'{project}.txt')
            elif base.endswith('_50k.txt'):
                prepare_latin_dictionary(shared, base.split('_')[0], path)
            elif base == 'wubi86.schema.yaml':
                # Use the existing Luna dictionary for z-prefix reverse lookup.
                schema = path.read_text(encoding='utf-8').replace('    - pinyin_simp', '    - luna_pinyin_simp')
                schema = schema.replace('  dictionary: pinyin_simp', '  dictionary: luna_pinyin')
                schema = schema.replace('    - table_translator', '    - table_translator\n  filters: [simplifier, uniquifier]')
                schema += '\nsimplifier:\n  option_name: wenxin_traditional\n  opencc_config: s2t.json\n'
                (shared / base).write_text(schema, encoding='utf-8')
            else:
                shutil.copyfile(path, shared / base)
    (licenses / 'SOURCES.txt').write_text(
        '\n'.join(f'https://github.com/{repo}/tree/{revision}' for repo, (revision, _) in INPUT_SOURCES.items())
        + '\nFrequencyWords language wordlists: derived from OpenSubtitles, CC BY-SA 4.0.\n'
        + 'https://creativecommons.org/licenses/by-sa/4.0/\n'
        + 'Converted to Rime dictionaries, with romanized key codes and frequencies.\n',
        encoding='utf-8',
    )


def prepare_latin_dictionary(shared, lang, source):
    schema = f'wenxin_{lang}'
    with (shared / f'{schema}.dict.yaml').open('w', encoding='utf-8') as output:
        output.write(f'---\nname: {schema}\nversion: "1"\nsort: by_weight\nuse_preset_vocabulary: false\n...\n')
        for line in source.read_text(encoding='utf-8').splitlines():
            word, _, frequency = line.rpartition(' ')
            if not word.isalpha() or not frequency.isdecimal():
                continue
            base = word.replace('œ', 'oe').replace('æ', 'ae')
            code = ''.join(c for c in unicodedata.normalize('NFKD', base) if not unicodedata.combining(c))
            if re.fullmatch('[a-z]+', code):
                output.write(f'{word}\t{code}\t{frequency}\n')


def prepare_continuations(shared, character_map):
    """Index longer Rime essay entries by prefix and keep their highest-frequency tails."""
    chars = {}
    for line in character_map.read_text(encoding='utf-8').splitlines():
        key, tab, values = line.partition('\t')
        if tab and len(key) == 1 and values.strip():
            chars[ord(key)] = values.split()[0]

    by_prefix = {}
    for line in (shared / 'essay.txt').read_text(encoding='utf-8').splitlines():
        word, _, count = line.partition('\t')
        if not count.isdecimal() or not 4 <= len(word) <= 11 or not re.fullmatch('[一-龯]+', word):
            continue
        frequency = int(count)
        if frequency < 30:
            continue
        for mode, variant in (("t:", word), ("s:", word.translate(chars))):
            for size in range(max(2, len(variant) - 5), min(6, len(variant) - 2) + 1):
                prefix, tail = variant[:size], variant[size:]
                tails = by_prefix.setdefault(mode + prefix, {})
                tails[tail] = max(tails.get(tail, 0), frequency)

    with closing(sqlite3.connect(shared / 'wenxin-continuations.db')) as db, db:
        db.execute('CREATE TABLE tails (prefix TEXT PRIMARY KEY, words TEXT NOT NULL) WITHOUT ROWID')
        db.executemany('INSERT INTO tails VALUES (?, ?)', (
            (prefix, ' '.join(sorted(tails, key=lambda tail: (-tails[tail], tail))[:4]))
            for prefix, tails in sorted(by_prefix.items())
        ))


def prepare_assets():
    """Materialize git symlinks on Windows without modifying upstream source files."""
    source = ROOT / 'wenxin-android'
    assets = source / 'app/src/main/assets'
    output = (source / 'app/build/prepared-assets').resolve()
    build_dir = (source / 'app/build').resolve()
    if not output.is_relative_to(build_dir) or output == build_dir:
        raise ValueError('Unsafe generated assets directory')
    entries = subprocess.check_output(
        ['git', '-c', f'safe.directory={source.as_posix()}', 'ls-files', '--stage', '-z', 'app/src/main/assets'], cwd=source
    ).decode('utf-8').split('\0')
    symlinks = {entry.split('\t', 1)[1] for entry in entries if entry.startswith('120000 ')}
    # This directory contains generated build data only. It must not retain removed assets.
    if output.exists():
        shutil.rmtree(output)
    output.mkdir(parents=True)
    count = 0
    for item in assets.rglob('*'):
        if item.is_dir():
            continue
        relative = item.relative_to(source).as_posix()
        original = item
        if relative in symlinks:
            link = item.readlink() if item.is_symlink() else pathlib.Path(item.read_text(encoding='utf-8').strip())
            original = (item.parent / link).resolve()
            if not original.is_relative_to(source.resolve()) or not original.is_file():
                raise ValueError(f'Missing or unsafe linked input asset: {relative}; initialize submodules first')
        destination = output / item.relative_to(assets)
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(original, destination)
        count += 1
    predict_db = fetch('rime-predict-data-1.0.db', PREDICT_DB_URL, PREDICT_DB_SHA)
    shutil.copyfile(predict_db, output / 'shared/predict.db')
    count += 1
    prepare_input_assets(output)
    prepare_continuations(output / 'shared', source / 'app/src/main/jni/OpenCC/data/dictionary/TSCharacters.txt')
    print(f'Prepared {count} real input assets; resolved {len(symlinks)} tracked symbolic links.')


if __name__ == '__main__':
    prepare()
    prepare_assets()
