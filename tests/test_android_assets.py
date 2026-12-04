"""Regression cases for Windows checkout links and generated input resources."""
import importlib.util
import pathlib
import tempfile
import unittest
from unittest.mock import patch

ROOT = pathlib.Path(__file__).resolve().parent.parent
spec = importlib.util.spec_from_file_location('prepare_android', ROOT / 'scripts/prepare-android.py')
prepare = importlib.util.module_from_spec(spec)
spec.loader.exec_module(prepare)


class PrepareAssetsTests(unittest.TestCase):
    def setUp(self):
        cache = ROOT / '.build-cache/test-assets'
        cache.mkdir(parents=True, exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(dir=cache)
        self.root = pathlib.Path(self.temporary.name)
        self.source = self.root / 'wenxin-android'
        self.assets = self.source / 'app/src/main/assets/shared'
        self.assets.mkdir(parents=True)
        (self.assets / 'essay.txt').write_text('漢字輸入\t50\n', encoding='utf-8')
        character_map = self.source / 'app/src/main/jni/OpenCC/data/dictionary/TSCharacters.txt'
        character_map.parent.mkdir(parents=True)
        character_map.write_text('漢\t汉\n', encoding='utf-8')
        self.output = self.source / 'app/build/prepared-assets/shared'
        self.root_patch = patch.object(prepare, 'ROOT', self.root)
        self.root_patch.start()
        self.addCleanup(self.temporary.cleanup)
        self.addCleanup(self.root_patch.stop)

    def run_prepare(self, link=True):
        entry = b'120000 abc 0\tapp/src/main/assets/shared/default.yaml\0' if link else b''
        with patch.object(prepare.subprocess, 'check_output', return_value=entry):
            prepare.prepare_assets()

    def test_windows_link_contains_real_dictionary(self):
        target = self.source / 'app/data/rime/prelude/default.yaml'
        target.parent.mkdir(parents=True)
        target.write_text('schema_list:\n  - schema: luna_pinyin_simp\n', encoding='utf-8')
        link = self.assets / 'default.yaml'
        link.write_text('../../../../data/rime/prelude/default.yaml', encoding='utf-8')
        self.run_prepare()
        self.assertEqual((self.output / 'default.yaml').read_bytes(), target.read_bytes())
        self.assertTrue(link.read_text().startswith('../../'))

    def test_missing_submodule_does_not_package_a_path_string(self):
        (self.assets / 'default.yaml').write_text('../../../../data/rime/missing.yaml')
        with self.assertRaisesRegex(ValueError, 'Missing or unsafe'):
            self.run_prepare()
        self.assertFalse((self.output / 'default.yaml').exists())

    def test_outside_source_link_is_rejected(self):
        secret = self.root / 'outside.txt'
        secret.write_text('must not be packaged')
        (self.assets / 'default.yaml').write_text(str(secret))
        with self.assertRaisesRegex(ValueError, 'Missing or unsafe'):
            self.run_prepare()

    def test_removed_resources_do_not_survive_next_build(self):
        item = self.assets / 'old.txt'
        item.write_text('old')
        self.run_prepare(link=False)
        item.unlink()
        self.run_prepare(link=False)
        self.assertFalse((self.output / 'old.txt').exists())


if __name__ == '__main__':
    unittest.main()
