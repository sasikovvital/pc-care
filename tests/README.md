# Тесты PC Care

Запуск из корня `pc-care`:

```powershell
.\tests\run-tests.ps1
```

Скрипт:

1. собирает `out\pc-care.jar` через `build.ps1`;
2. компилирует Java-тесты из `tests\java` в `out\tests`;
3. запускает каждый тест в отдельном изолированном `PCCARE_HOME` (`out\tests-home\<имя>`), чтобы не затрагивать реальные данные пользователя;
4. проверяет принудительное удаление заблокированного файла с помощью `tests\helpers\lock-helper.ps1`.

Тесты `TrayEyeTest`, `ProgressDialogTest` и `ProgressDialogPaintTest` требуют графический рабочий стол Windows (не запускаются в headless-режиме). Для CI/headless-запуска используйте:

```powershell
.\tests\run-tests.ps1 -SkipGui
```

Опасные для реальной системы сценарии (откат установки, удаление реальных программ, перезагрузка Windows) в публичный набор не входят: их следует выполнять вручную на тестовой машине с резервной копией.

## Стресс-тест перехвата установщиков

```powershell
.\tests\run-stress.ps1
```

Запускает `SandboxStressTest`: 5 шагов — 20, 40, 60, 80, 100 одновременно запускаемых «установщиков» (безопасные копии `PING.EXE` с именами `setup_*.exe` во временной папке) при включённом режиме нагрузочного перехвата `InstallWatcher` (перехват = остановка процесса, без GUI-сценария песочницы). Для каждого шага печатается строка `STEP;THREADS;LAUNCHED;CAUGHT;SLIPPED;TIME_MS`: сколько запущено, сколько перехвачено PC Care, сколько прорвалось. Тест работает в изолированном `PCCARE_HOME` (`out\tests-home\SandboxStressTest`), после шага убивает оставшиеся процессы и удаляет временные файлы.

## Стресс-тест настоящей песочницы PCCareSandbox

```powershell
.\tests\run-stress-box.ps1
```

Запускает `SandboxBoxStressTest`: 5 шагов — 20, 40, 60, 80, 100 потоков, каждый запускает `stress-sleep.exe` (спит 120 с, без окна; исходник `tests\helpers\stress-sleep.cs`, собирается через `csc`) в настоящий ящик Sandboxie `PCCareSandbox` командой `Start.exe /box:PCCareSandbox` — той же, что использует `SandboxBridge.launchInBox`, но без PowerShell-обёртки. Перед запуском поднимается портативный Sandboxie (`SandboxBridge.preparePortableSandboxie`) — **без прав администратора появится запрос UAC, подтвердите его**. `av\sandboxie` копируется в изолированный `PCCARE_HOME` (`out\tests-home\SandboxBoxStressTest`). Строка результата: `STEP;THREADS;START_OK;IN_BOX;OUTSIDE;MISSING;TIME_MS` — сколько было запущено, сколько Start.exe вернул код 0, сколько процессов реально в песочнице (по `/listpids` ящика), сколько мимо песочницы (работают, но в списке ящика отсутствуют), сколько не появилось. После шага ящик очищается, по завершении elevated-наблюдатель снимает службы SbieSvc/SbieDrv и удаляет тестовый ящик.
