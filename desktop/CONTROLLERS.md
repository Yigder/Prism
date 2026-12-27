# Using a controller on Linux

Prism Desktop uses the system's SDL 3 library (`libSDL3.so.0`) to read gamepads. If you use Steam Input, choose its **Gamepad** template. The title bar shows shortcuts when Prism detects a controller.

| Xbox layout | Action |
| --- | --- |
| D-pad or left stick | Move the outline between controls |
| A / B | Select / dismiss or go back |
| Menu or right stick click (R3) | Open or close Now Playing |
| X / Y | Play or pause / focus Search |
| LB / RB | Previous / next track |
| LT / RT | Lower / raise the volume |
| Right stick left / right | Seek back / forward 10 seconds per flick |
| Right stick up / down | Move to the previous / next control in Tab order |
| View | Open Settings |

Use the right stick up or down to leave a text field or slider that uses the arrow keys. In Steam, press **Steam + X** to type in Search.

Prism responds while its window or a dialog has focus. To use a custom keyboard mapping instead, set `PRISM_GAMEPAD=0` before launching Prism to avoid duplicate input.
