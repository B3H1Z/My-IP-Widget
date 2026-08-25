import json
import os


APP_DIR_NAME = "My-IP-Widget"
SETTINGS_FILE_NAME = "settings.json"
SHOW_WIDGET_AT_STARTUP = "show_widget_at_startup"
WIDGET_POSITION = "widget_position"


def get_settings_path():
    settings_root = os.environ.get("APPDATA", os.path.expanduser("~"))
    return os.path.join(settings_root, APP_DIR_NAME, SETTINGS_FILE_NAME)


def load_settings(settings_path=None):
    settings_path = settings_path or get_settings_path()
    try:
        with open(settings_path, "r", encoding="utf-8") as settings_file:
            settings = json.load(settings_file)
        return settings if isinstance(settings, dict) else {}
    except (OSError, ValueError, TypeError, AttributeError):
        return {}


def save_settings(settings, settings_path=None):
    settings_path = settings_path or get_settings_path()

    try:
        os.makedirs(os.path.dirname(settings_path), exist_ok=True)
        with open(settings_path, "w", encoding="utf-8") as settings_file:
            json.dump(settings, settings_file, indent=2)
        return True
    except OSError as error:
        print(f"Could not save settings: {error}")
        return False


def load_show_widget_at_startup(settings_path=None):
    settings = load_settings(settings_path)
    value = settings.get(SHOW_WIDGET_AT_STARTUP, True)
    return value if isinstance(value, bool) else True


def save_show_widget_at_startup(show_widget_at_startup, settings_path=None):
    settings = load_settings(settings_path)
    settings[SHOW_WIDGET_AT_STARTUP] = show_widget_at_startup
    return save_settings(settings, settings_path)


def load_widget_position(settings_path=None):
    position = load_settings(settings_path).get(WIDGET_POSITION)
    if not isinstance(position, dict):
        return None

    x = position.get("x")
    y = position.get("y")
    if (
        not isinstance(x, int)
        or isinstance(x, bool)
        or not isinstance(y, int)
        or isinstance(y, bool)
    ):
        return None

    return x, y


def save_widget_position(x, y, settings_path=None):
    settings = load_settings(settings_path)
    settings[WIDGET_POSITION] = {"x": int(x), "y": int(y)}
    return save_settings(settings, settings_path)
