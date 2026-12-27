// PC Care: маленький нативный запускатор (без Java и без консольного окна).
// Собирается дважды из этого файла:
//   без ADMIN -> обычный запуск PC Care
//   /define:ADMIN -> запуск с запросом прав администратора (UAC)
// DRYRUN используется только при тестировании: пишет целевую строку в файл и выходит.
using System;
using System.Diagnostics;
using System.IO;
using System.Windows.Forms;

static class Launcher
{
#if ADMIN
    static readonly bool IsAdmin = true;
#else
    static readonly bool IsAdmin = false;
#endif

    [STAThread]
    static int Main(string[] args)
    {
        string baseDir = AppDomain.CurrentDomain.BaseDirectory;
        string target = Path.GetFullPath(Path.Combine(baseDir, "pc-care\\dist\\PC Care\\PC Care.exe"));

#if DRYRUN
        string probe = Environment.GetEnvironmentVariable("PCCARE_LAUNCHER_PROBE");
        if (string.IsNullOrEmpty(probe)) probe = Path.Combine(Path.GetTempPath(), "pccare-launcher-probe.txt");
        File.WriteAllText(probe, (IsAdmin ? "admin" : "normal") + "\n" + target + "\n" + File.Exists(target));
        return 0;
#endif

        if (!File.Exists(target))
        {
            MessageBox.Show(
                "Не найден файл программы:\n" + target + "\n\nСкопируйте папку pc-care целиком рядом с этим файлом (в одну папку) и запустите снова.",
                "PC Care", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 1;
        }

        try
        {
            ProcessStartInfo psi = new ProcessStartInfo();
            psi.FileName = target;
            psi.WorkingDirectory = Path.GetDirectoryName(target);
            psi.UseShellExecute = true;
            if (IsAdmin) psi.Verb = "runas";
            Process.Start(psi);
            return 0;
        }
        catch (System.ComponentModel.Win32Exception ex)
        {
            // 1223 — пользователь отменил запрос UAC: молча выходим
            if (ex.NativeErrorCode != 1223)
            {
                MessageBox.Show("Не удалось запустить PC Care:\n" + ex.Message, "PC Care", MessageBoxButtons.OK, MessageBoxIcon.Error);
            }
            return 1;
        }
        catch (Exception ex)
        {
            MessageBox.Show("Не удалось запустить PC Care:\n" + ex.Message, "PC Care", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 1;
        }
    }
}
