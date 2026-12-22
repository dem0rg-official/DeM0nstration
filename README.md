<p align="center"><img src="docs/icon.png" width="120" alt="DeM0nstration"></p>

<h1 align="center">DeM0nstration</h1>
<p align="center">Удалённое управление ПК на Linux со смартфона на Android: экран, тачпад, клавиатура, терминал, приложения, Wake-on-LAN.</p>

## Возможности

- **Экран** в реальном времени, тап по экрану = клик, видимый курсор, зум и перемещение.
- **Тачпад и полная клавиатура** (EN/RU, цифры, F1–F12, Ctrl/Alt/Super/Shift с залипанием, медиа-клавиши).
- **Приложения**: список с иконками, запуск, запущенные — отдельной категорией, можно закрыть.
- **Терминал** (PTY, ваш шелл и окружение) и **логи** journalctl.
- **Быстрые команды**: питание, блокировка, свои скрипты и ярлыки.
- **Мониторинг**: CPU, GPU, RAM, температуры; статус ПК (включён / запускается / выключен).
- **Wake-on-LAN**, несколько ПК с переключением LAN ↔ WAN, 11 тем (включая системную), Material 3 Expressive.
- **Безопасность**: пароль (PBKDF2) + JWT, HTTPS/WSS, sudo-пароль запрашивается в приложении и не сохраняется.

## Как это устроено

| Часть | Технологии |
|---|---|
| Сервер на ПК | Python 3, FastAPI, Uvicorn, systemd user-служба |
| Приложение | Kotlin, Jetpack Compose, Rust-ядро (JNI) |
| Сеть | LAN: HTTPS с самоподписанным сертификатом. WAN: Tailscale Funnel (VPN на телефоне не нужен) |

Захват экрана и ввод: Wayland (`grim`, `uinput`, `hyprctl`) с фолбэком на X11 (`maim`, `xdotool`).

## Установка

### 1. На ПК

```bash
git clone https://github.com/dem0rg-official/DeM0nstration && cd DeM0nstration
./dem0 install            # спросит пароль и режим сети (LAN / LAN+WAN)
```

Скрипт ставит пакеты, настраивает `/dev/uinput`, Wake-on-LAN, окружение Python, TLS-сертификат,
файрвол, (опционально) Tailscale Funnel и запускает службу. В конце он покажет адреса и
**строку быстрого импорта** `dem0://connect?...` (а также QR-код, если установлен `qrencode`).
Повторно показать: `./dem0 info`.

Поддерживается **Arch Linux** (проверено). Debian/Fedora/openSUSE — экспериментально.

### 2. На телефоне

1. Скачайте `DeM0nstration-vX.Y.Z.apk` из [Releases](../../releases) и установите (разрешите установку из неизвестных источников).
2. Вкладка «Устройства» → «Добавить ПК» → вставьте строку быстрого импорта (или введите адреса вручную) и пароль.
3. Для Wake-on-LAN нужен MAC и включённый WOL в BIOS — они уже есть в строке импорта.

## Управление ПК-частью

```
./dem0 status | info | logs
./dem0 enable | disable | start | stop | restart
./dem0 password        # сменить пароль
./dem0 cert            # перевыпустить сертификат
./dem0 build-apk       # собрать приложение (DeM0nstration-vX.Y.Z.apk)
./dem0 uninstall
```

Свои быстрые команды — в разделе `actions:` файла `config.yaml` или прямо из приложения.

## Сборка APK

```bash
./dem0 build-apk --setup   # один раз: gradle, Android SDK/NDK
./dem0 build-apk           # результат: DeM0nstration-v<версия>.apk (версия из android/app/build.gradle.kts)
```

APK подписан debug-ключом. Для магазина используйте свой keystore (не коммитьте его).

## Структура

```
dem0                  единая CLI-команда управления
scripts/lib/common.sh определение дистрибутива, пакеты, сеть
server/               FastAPI-сервер
packaging/            systemd-юнит, udev-правила
android/              приложение (Compose + Rust-ядро)
web/                  резервный веб-клиент (PWA)
config.example.yaml   шаблон настроек (рабочий config.yaml не попадает в Git)
```

## Безопасность

Не открывайте порт 8765 в интернет напрямую — используйте Tailscale Funnel или оставайтесь в LAN.
`config.yaml` (хэш пароля, JWT-секрет) и `certs/` исключены из Git. Если секрет утёк: `./dem0 password` и удалите `jwt_secret` в `config.yaml`.

## Лицензия

MIT
