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
