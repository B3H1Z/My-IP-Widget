import json
import os
import tempfile
import unittest
from unittest.mock import patch

from settings import (
    get_settings_path,
    load_show_widget_at_startup,
    load_widget_position,
    save_show_widget_at_startup,
    save_widget_position,
)


class StartupSettingTests(unittest.TestCase):
    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.settings_path = os.path.join(self.temp_dir.name, "settings.json")

    def tearDown(self):
        self.temp_dir.cleanup()

    def test_defaults_to_showing_widget_when_settings_do_not_exist(self):
        self.assertTrue(load_show_widget_at_startup(self.settings_path))

    def test_uses_the_windows_appdata_folder(self):
        with patch.dict(os.environ, {"APPDATA": self.temp_dir.name}):
            expected_path = os.path.join(
                self.temp_dir.name,
                "My-IP-Widget",
                "settings.json"
            )
            self.assertEqual(get_settings_path(), expected_path)

    def test_saves_and_loads_disabled_setting(self):
        self.assertTrue(
            save_show_widget_at_startup(False, self.settings_path)
        )
        self.assertFalse(load_show_widget_at_startup(self.settings_path))

    def test_saves_and_loads_enabled_setting(self):
        self.assertTrue(
            save_show_widget_at_startup(True, self.settings_path)
        )
        self.assertTrue(load_show_widget_at_startup(self.settings_path))

    def test_saves_and_loads_widget_position(self):
        self.assertTrue(save_widget_position(640, 320, self.settings_path))
        self.assertEqual(
            load_widget_position(self.settings_path),
            (640, 320)
        )

    def test_supports_negative_coordinates_for_secondary_monitors(self):
        self.assertTrue(save_widget_position(-1280, -50, self.settings_path))
        self.assertEqual(
            load_widget_position(self.settings_path),
            (-1280, -50)
        )

    def test_position_and_startup_setting_do_not_overwrite_each_other(self):
        save_widget_position(100, 200, self.settings_path)
        save_show_widget_at_startup(False, self.settings_path)

        self.assertEqual(load_widget_position(self.settings_path), (100, 200))
        self.assertFalse(load_show_widget_at_startup(self.settings_path))

    def test_defaults_to_showing_widget_when_settings_are_invalid(self):
        with open(self.settings_path, "w", encoding="utf-8") as settings_file:
            settings_file.write("not valid json")

        self.assertTrue(load_show_widget_at_startup(self.settings_path))

    def test_defaults_to_showing_widget_when_value_is_not_boolean(self):
        with open(self.settings_path, "w", encoding="utf-8") as settings_file:
            json.dump({"show_widget_at_startup": "no"}, settings_file)

        self.assertTrue(load_show_widget_at_startup(self.settings_path))

    def test_ignores_invalid_widget_position(self):
        with open(self.settings_path, "w", encoding="utf-8") as settings_file:
            json.dump(
                {"widget_position": {"x": "100", "y": 200}},
                settings_file
            )

        self.assertIsNone(load_widget_position(self.settings_path))


if __name__ == "__main__":
    unittest.main()
