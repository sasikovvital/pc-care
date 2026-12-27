# Сторонние компоненты

Исходный код PC Care распространяется по лицензии MIT (см. LICENSE). PC Care может использовать или упаковывать следующие сторонние компоненты — каждый распространяется под собственной лицензией.

| Компонент | Назначение | Лицензия / ссылка |
|---|---|---|
| ClamAV | открытый антивирусный сканер и базы сигнатур (`av/clamav`, `clamscan.exe`, `libclamav.dll`) | GNU GPL v2 — текст в `av/clamav/COPYING.txt`; https://www.clamav.net/ |
| Sandboxie Plus | портативная песочница (`av/sandboxie`) | GPL v3 — текст в `av/sandboxie/LICENSE.txt`; https://github.com/sandboxie-plus/Sandboxie |
| 7-Zip (`7zr.exe`) | упаковка/распаковка `av.pak` | GNU LGPL + ограничения unRAR; текст в `tools/7ZIP-LICENSE.txt`; https://www.7-zip.org/ |
| OpenJDK runtime | встроенная среда выполнения Java в портативной сборке | GPL v2 with Classpath Exception; https://openjdk.org/legal/ |
| VirusTotal API | необязательная онлайн-проверка по SHA-256/загрузке файла | условия VirusTotal; https://www.virustotal.com/ |

## Важно для распространителей

- Крупные сторонние бинарники (`av/`, `dist/`, `out/`) **не входят в Git-репозиторий** и при необходимости добавляются в локальную сборку или релизный архив.
- При публикации готовой сборки с ClamAV/Sandboxie/7-Zip/OpenJDK сохраняйте тексты их лицензий и ссылки на исходный код соответствующих версий.
- PC Care не изменяет лицензионные файлы сторонних компонентов; перед распространением проверьте актуальные условия у правообладателей.
