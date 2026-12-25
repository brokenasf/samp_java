# SAMP World

Мод Fabric для Minecraft 26.4.1: Minecraft становится клиентом SA-MP 0.3.7.
Мир рисуется оригинальными моделями и текстурами GTA San Andreas из установленной игры,
игроки и актёры показаны моделями Minecraft.

## Запуск

1. Нужны GTA San Andreas с SA-MP. Папка берётся из реестра (`HKCU\Software\SAMP`),
   либо указывается в `config/sampworld.properties`: `gta=F:/GTA_SAMP`.
2. Собрать: `./gradlew build` (JDK 25), мод появится в `build/libs`.
3. Положить его вместе с Fabric API в папку `mods`.
4. Сетевая игра → «Добавить сервер» → адрес `samp://ip:7777`.

## Управление на сервере

WASD — бег, Shift — спринт, Alt — шаг, C или Ctrl — присед, F — машина (и закончить танец, выбросить бутылку),
G — пассажиром, Tab — список игроков, M или Esc → «Карта» — карта с зонами, значками и игроками.
Y, N, H и клавиши цифрового блока 2, 4, 6, 8 уходят серверу. В машине: H — гудок и сирена, Ctrl и Alt — кнопки огня,
Q и E — взгляд в стороны, 2 или Num + — задание и шасси самолёта, Num 2 и Num 8 — поднять и опустить стрелу эвакуатора,
пробел — ручник.

Сообщения сервера и то, что из них работает, — [docs/protocol.md](docs/protocol.md).

## Устройство

| Пакет | Что делает |
|---|---|
| `run.samp.gta` | Читает IMG, IDE, IPL, DFF, TXD, COL и water.dat |
| `run.samp.net` | RakNet 2.52, запрос информации о сервере, сообщения SA-MP |
| `run.samp.gta.vehicle` | Машины: внешний вид, тюнинг, повреждения, `handling.cfg`, `carcols.dat` |
| `run.samp.client.world.vehicle` | Движение машин и их движущиеся части |
| `run.samp.client` | Сессия, рендер карты, ходьба по коллизии, игроки, интерфейс |

Таблицы `resources/samp` выгружены из Rust-клиента (`samp_de/client/src/networking`)
и `dependencies/raknet-legacy`.

Оружие описано в [docs/combat.md](docs/combat.md): левая кнопка стреляет, правая целится, колесо и цифры меняют оружие.

`vehicle_colours.txt` — 256 цветов машин, которыми SA-MP заменяет таблицу игры.

## Проверка

`./gradlew runClientGameTest` запускает игру, входит на локальный сервер-заглушку
и сохраняет скриншоты в `build/run/clientGameTest/screenshots`.

## Чужой код

MP3 в аудиопотоках разбирает [JLayer](http://www.javazoom.net) (LGPL), тексты лицензий — в `META-INF/licenses`.
