import ctypes
from ctypes import wintypes
import os
import sys
import threading
import time
import requests
from tkinter import *
from PIL import Image, ImageTk
from idlelib.tooltip import Hovertip
import pystray
from pystray import Icon as Icon, MenuItem as MenuItem
import darkdetect
from settings import (
    load_show_widget_at_startup,
    load_widget_position,
    save_show_widget_at_startup,
    save_widget_position,
)

def resource_path(relative_path):
    if hasattr(sys, '_MEIPASS'):
        # If running in a PyInstaller bundle
        return os.path.join(sys._MEIPASS, relative_path)
    return os.path.join(os.path.abspath('.'), relative_path)

REQUEST_TIMEOUT = 5
IMG_DIR = resource_path("assets/images")
PIRATE_FLAG = f"{IMG_DIR}/pirate_flag.png"
MINIMUM_VISIBLE_PIXELS = 20


def enable_dpi_awareness():
    try:
        ctypes.windll.shcore.SetProcessDpiAwareness(1)
    except (AttributeError, OSError):
        try:
            ctypes.windll.user32.SetProcessDPIAware()
        except (AttributeError, OSError):
            pass


class Application:
    def __init__(self):
        enable_dpi_awareness()
        self.stop_program = False
        self.state = 0
        self.last_ip = None
        self.show_widget_at_startup = load_show_widget_at_startup()
        self.widget_position = load_widget_position()

        self.root = Tk()
        if not self.show_widget_at_startup:
            self.root.withdraw()
        self.root.overrideredirect(True)

        self.root.title("MyIP Widget")
        self.root.iconbitmap(f"{IMG_DIR}\\icon.ico")

        self.detect_theme()

        self.lab1 = Label(self.root, bg=self.bg_color)
        self.lab1.bind("<Button-3>", self.hide_window)
        self.lab2 = Label(self.root, bd=0, bg=self.bg_color, fg=self.fg_color, highlightthickness=0, borderwidth=0)
        self.lab3 = Label(self.root, bd=0, bg=self.bg_color, fg=self.fg_color, highlightthickness=0, borderwidth=0)

        self.lab1.grid(row=1, column=1)
        self.lab2.grid(row=2, column=1)
        self.lab3.grid(row=3, column=1)

        Hovertip(self.lab1, 'right click to close')

        self.icon = pystray.Icon("ping")
        self.icon.icon = Image.open(PIRATE_FLAG)
        self.icon.menu = pystray.Menu(
            MenuItem('Show', self.show_window),
            MenuItem(
                'Display widget at startup',
                self.toggle_show_widget_at_startup,
                checked=lambda item: self.show_widget_at_startup
            ),
            pystray.Menu.SEPARATOR,
            MenuItem('Quit', self.quit_window)
        )
        self.icon.run_detached()
        # self.root.wm_attributes("-transparentcolor", self.bg_color)
        self.root.attributes("-alpha", 0.7)
        self.root.attributes('-topmost', True)
        self.root.configure(bg=self.bg_color)
        self.root.bind("<B1-Motion>", self.move_window)
        self.root.bind("<ButtonRelease-1>", self.save_window_position)

        if self.widget_position:
            self.set_window_position(*self.widget_position)

        self.thread2 = threading.Thread(target=self.update_data)
        self.thread2.start()

    def detect_theme(self):
        theme = darkdetect.theme()

        if theme == "Dark":
            self.bg_color = "black"
            self.fg_color = "white"
        else:
            self.bg_color = "white"
            self.fg_color = "black"

    def move_window(self, event):
        self.set_window_position(event.x_root, event.y_root)

    def set_window_position(self, x, y):
        x, y = self.keep_position_on_screen(x, y)

        if x >= 0 and y >= 0:
            self.root.geometry(f"+{x}+{y}")
            return

        try:
            user32 = ctypes.windll.user32
            user32.GetParent.argtypes = [wintypes.HWND]
            user32.GetParent.restype = wintypes.HWND
            user32.SetWindowPos.argtypes = [
                wintypes.HWND,
                wintypes.HWND,
                ctypes.c_int,
                ctypes.c_int,
                ctypes.c_int,
                ctypes.c_int,
                wintypes.UINT,
            ]
            user32.SetWindowPos.restype = wintypes.BOOL

            inner_window = self.root.winfo_id()
            top_level_window = user32.GetParent(inner_window) or inner_window
            flags = 0x0001 | 0x0004 | 0x0010
            moved = user32.SetWindowPos(
                top_level_window,
                0,
                x,
                y,
                0,
                0,
                flags
            )
            if moved:
                return
        except (AttributeError, OSError):
            pass

        x_offset = f"+{x}" if x >= 0 else str(x)
        y_offset = f"+{y}" if y >= 0 else str(y)
        self.root.geometry(f"{x_offset}{y_offset}")

    def keep_position_on_screen(self, x, y):
        try:
            user32 = ctypes.windll.user32
            virtual_left = user32.GetSystemMetrics(76)
            virtual_top = user32.GetSystemMetrics(77)
            virtual_width = user32.GetSystemMetrics(78)
            virtual_height = user32.GetSystemMetrics(79)

            maximum_x = (
                virtual_left + virtual_width - MINIMUM_VISIBLE_PIXELS
            )
            maximum_y = (
                virtual_top + virtual_height - MINIMUM_VISIBLE_PIXELS
            )
            x = min(max(x, virtual_left), maximum_x)
            y = min(max(y, virtual_top), maximum_y)
        except (AttributeError, OSError):
            pass

        return x, y

    def save_window_position(self, event):
        self.widget_position = (self.root.winfo_x(), self.root.winfo_y())
        save_widget_position(*self.widget_position)

    def quit_window(self):
        self.stop_program = True
        self.icon.icon = None
        self.icon.title = None
        self.icon.stop()
        self.root.destroy()

    def show_window(self):
        self.root.after(0, self.root.deiconify)

    def toggle_show_widget_at_startup(self):
        self.show_widget_at_startup = not self.show_widget_at_startup
        save_show_widget_at_startup(self.show_widget_at_startup)

    def hide_window(self, event):
        self.root.withdraw()

    def find_ip(self):
        try:
            req = requests.get("http://ip-api.com/json/", timeout=REQUEST_TIMEOUT)
            if req.status_code == 200:
                ip_data = req.json()
                return ip_data
            else:
                return False
        except Exception as e:
            print(e)
            return False

    def update_data(self):
        while not self.stop_program:
            ip = self.find_ip()
            if ip:
                ip_address = ip["query"]
                if ip_address != self.last_ip:
                    self.last_ip = ip_address
                    self.lab1.image = ImageTk.PhotoImage(image=Image.open(f"{IMG_DIR}\\flags\\{ip['countryCode']}.png"))
                    self.lab1.config(image=self.lab1.image)
                    self.lab2.config(text=ip["country"])
                    self.lab3.config(text=ip_address)
                    self.icon.icon = Image.open(f"{IMG_DIR}\\flags\\{ip['countryCode']}.png")
                    self.icon.title = ip_address
            else:
                self.last_ip = None
                self.lab1.image = ImageTk.PhotoImage(file=PIRATE_FLAG)
                self.lab1.config(image=self.lab1.image)
                self.lab2.config(text="No Internet")
                self.lab3.config(text="")
                self.icon.icon = Image.open(PIRATE_FLAG)
            time.sleep(5)

    def run(self):
        self.root.mainloop()
        os._exit(1)


if __name__ == '__main__':
    app = Application()
    app.run()
