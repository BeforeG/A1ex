using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.Net;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using System.Windows.Forms;

namespace A1exDesktop
{
    /// <summary>
    /// Native Windows GUI Desktop Launcher for A1ex.
    /// - Zero console window, warm parchment splash screen, optically-corrected desktop/tray icon
    /// - Single-instance protection with named EventWaitHandle window-activation signaling
    /// - Strict JSON health identity verification (service == "a1ex", status == "UP", non-empty instanceId)
    /// - Dedicated chrome-free desktop app window via Edge/Chrome --app mode with isolated profile
    /// - Keeps Muse proactive scheduler & alarms alive in System Tray with authenticated graceful shutdown
    /// - Attaches owned Java 21 child process to a Windows Job Object (with explicit Win32 error logging)
    /// </summary>
    internal static class Program
    {
        private const string BaseUrl = "http://127.0.0.1:18789";
        private const string DesktopUrl = BaseUrl + "/?nosplash=1";
        private const string HealthUrl = BaseUrl + "/api/v1/system/health";
        private const string MutexName = "Local\\A1exDesktopAppSingletonMutex_v1";
        internal const string OpenWindowEventName = "Local\\A1exDesktopOpenWindowEvent_v1";

        [STAThread]
        private static void Main(string[] args)
        {
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);

            bool noWindow = Array.Exists(args, a => string.Equals(a, "--no-window", StringComparison.OrdinalIgnoreCase));
            bool createdNew;
            using (var mutex = new Mutex(true, MutexName, out createdNew))
            {
                if (!createdNew)
                {
                    if (!noWindow)
                    {
                        SignalPrimaryOrOpenWhenReady();
                    }
                    return;
                }

                // Reuse an already healthy external A1ex instance without taking ownership of its lifecycle
                var existing = HealthProbe.Check(HealthUrl, 1200);
                if (existing != null && existing.IsHealthyA1ex)
                {
                    if (!noWindow)
                    {
                        AppWindowHelper.OpenDesktopWindow(DesktopUrl);
                    }
                    return;
                }

                string jarPath = ResolveJarPath();
                if (jarPath == null)
                {
                    MessageBox.Show(
                        "未找到 A1ex 可执行后端包 (a1ex-server-1.0.0.jar)。\n\n请在项目根目录运行 scripts\\build-all.ps1 完成构建后再启动。",
                        "A1ex — 缺少运行包",
                        MessageBoxButtons.OK,
                        MessageBoxIcon.Warning);
                    return;
                }

                string javaExe = ResolveJava21();
                if (javaExe == null)
                {
                    MessageBox.Show(
                        "未检测到 Java 21 运行环境 (JDK/JRE 21+)。\n\n请先安装 Java 21 并确保 java.exe 在系统 PATH 或 JAVA_HOME 中。",
                        "A1ex — 需要 Java 21",
                        MessageBoxButtons.OK,
                        MessageBoxIcon.Error);
                    return;
                }

                Application.Run(new A1exTrayContext(javaExe, jarPath, noWindow));
            }
        }

        private static void SignalPrimaryOrOpenWhenReady()
        {
            try
            {
                using (var openEvt = EventWaitHandle.OpenExisting(OpenWindowEventName))
                {
                    openEvt.Set();
                    return;
                }
            }
            catch
            {
                // Primary may still be initializing; poll briefly until ready then open window
            }

            var sw = Stopwatch.StartNew();
            while (sw.ElapsedMilliseconds < 15000)
            {
                var probe = HealthProbe.Check(HealthUrl, 1000);
                if (probe != null && probe.IsHealthyA1ex)
                {
                    AppWindowHelper.OpenDesktopWindow(DesktopUrl);
                    return;
                }
                Thread.Sleep(350);
            }
        }

        private static string ResolveJarPath()
        {
            string exeDir = AppDomain.CurrentDomain.BaseDirectory;
            string[] candidates = new[]
            {
                Path.Combine(exeDir, "a1ex-server", "target", "a1ex-server-1.0.0.jar"),
                Path.Combine(exeDir, "a1ex-server-1.0.0.jar"),
                Path.Combine(exeDir, "app", "a1ex-server-1.0.0.jar"),
                Path.GetFullPath(Path.Combine(exeDir, "..", "a1ex-server", "target", "a1ex-server-1.0.0.jar"))
            };
            foreach (var c in candidates)
            {
                if (File.Exists(c)) return c;
            }
            return null;
        }

        private static string ResolveJava21()
        {
            string javaHome = Environment.GetEnvironmentVariable("JAVA_HOME");
            if (!string.IsNullOrWhiteSpace(javaHome))
            {
                string fromHome = Path.Combine(javaHome.Trim(), "bin", "java.exe");
                if (File.Exists(fromHome) && IsJava21OrHigher(fromHome)) return fromHome;
            }
            if (IsJava21OrHigher("java.exe")) return "java.exe";
            if (File.Exists(@"D:\Java\bin\java.exe") && IsJava21OrHigher(@"D:\Java\bin\java.exe")) return @"D:\Java\bin\java.exe";
            return null;
        }

        private static bool IsJava21OrHigher(string javaPath)
        {
            try
            {
                var psi = new ProcessStartInfo
                {
                    FileName = javaPath,
                    Arguments = "-version",
                    UseShellExecute = false,
                    RedirectStandardError = true,
                    RedirectStandardOutput = true,
                    CreateNoWindow = true
                };
                using (var proc = Process.Start(psi))
                {
                    if (proc == null) return false;
                    var errTask = proc.StandardError.ReadToEndAsync();
                    var outTask = proc.StandardOutput.ReadToEndAsync();
                    if (!proc.WaitForExit(5000))
                    {
                        try { proc.Kill(); } catch { }
                        return false;
                    }
                    if (proc.ExitCode != 0) return false;
                    Task.WaitAll(new Task[] { errTask, outTask }, 1500);
                    string text = (errTask.IsCompleted ? errTask.Result : "") + "\n" + (outTask.IsCompleted ? outTask.Result : "");
                    var m = Regex.Match(text, "(?:version\\s+\"|^(?:java|openjdk)\\s+)(\\d+)", RegexOptions.Multiline | RegexOptions.IgnoreCase);
                    if (!m.Success) return false;
                    int major = int.Parse(m.Groups[1].Value);
                    return major >= 21;
                }
            }
            catch
            {
                return false;
            }
        }
    }

    internal sealed class HealthInfo
    {
        public bool IsHealthyA1ex;
        public string InstanceId;
    }

    internal static class HealthProbe
    {
        public static HealthInfo Check(string url, int timeoutMs)
        {
            try
            {
                var req = (HttpWebRequest)WebRequest.Create(url);
                req.Method = "GET";
                req.Timeout = timeoutMs;
                req.ReadWriteTimeout = timeoutMs;
                req.AllowAutoRedirect = false;
                using (var resp = (HttpWebResponse)req.GetResponse())
                {
                    if ((int)resp.StatusCode != 200) return null;
                    using (var stream = resp.GetResponseStream())
                    {
                        if (stream == null) return null;
                        using (var reader = new StreamReader(stream, Encoding.UTF8))
                        {
                            string body = reader.ReadToEnd();
                            var ser = new JavaScriptSerializer();
                            var map = ser.Deserialize<Dictionary<string, object>>(body);
                            if (map == null) return null;

                            object stObj, svcObj, instObj;
                            string status = map.TryGetValue("status", out stObj) && stObj != null ? stObj.ToString() : null;
                            string service = map.TryGetValue("service", out svcObj) && svcObj != null ? svcObj.ToString() : null;
                            string instanceId = map.TryGetValue("instanceId", out instObj) && instObj != null ? instObj.ToString().Trim() : null;

                            bool ok = string.Equals(status, "UP", StringComparison.OrdinalIgnoreCase)
                                && string.Equals(service, "a1ex", StringComparison.OrdinalIgnoreCase)
                                && !string.IsNullOrEmpty(instanceId);
                            return new HealthInfo
                            {
                                IsHealthyA1ex = ok,
                                InstanceId = instanceId
                            };
                        }
                    }
                }
            }
            catch
            {
                return null;
            }
        }
    }

    internal static class AppWindowHelper
    {
        public static void OpenDesktopWindow(string url)
        {
            string browser = FindChromiumAppHost();
            if (browser != null)
            {
                string profileDir = Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                    "A1ex",
                    "AppWindowProfile");
                Directory.CreateDirectory(profileDir);

                var psi = new ProcessStartInfo
                {
                    FileName = browser,
                    Arguments = string.Format(
                        "--app=\"{0}\" --user-data-dir=\"{1}\" --window-size=1420,900 --no-first-run --no-default-browser-check --disable-features=msEdgeSidebarV2",
                        url,
                        profileDir),
                    UseShellExecute = false
                };
                Process.Start(psi);
                return;
            }

            Process.Start(new ProcessStartInfo { FileName = url, UseShellExecute = true });
        }

        private static string FindChromiumAppHost()
        {
            string[] candidates = new[]
            {
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86), "Microsoft", "Edge", "Application", "msedge.exe"),
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "Microsoft", "Edge", "Application", "msedge.exe"),
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "Google", "Chrome", "Application", "chrome.exe"),
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86), "Google", "Chrome", "Application", "chrome.exe"),
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Google", "Chrome", "Application", "chrome.exe")
            };
            foreach (var c in candidates)
            {
                if (File.Exists(c)) return c;
            }
            return null;
        }
    }

    internal sealed class WarmSplashForm : Form
    {
        private readonly Label _statusLabel;
        private readonly System.Windows.Forms.Timer _animTimer;
        private float _pulse;

        public WarmSplashForm(Icon appIcon)
        {
            FormBorderStyle = FormBorderStyle.None;
            StartPosition = FormStartPosition.CenterScreen;
            Size = new Size(420, 210);
            BackColor = Color.FromArgb(245, 241, 233);
            TopMost = true;
            ShowInTaskbar = true;
            Text = "A1ex 正在启动…";
            if (appIcon != null) Icon = appIcon;
            DoubleBuffered = true;

            var title = new Label
            {
                Text = "A1ex",
                Font = new Font("Georgia", 26f, FontStyle.Regular),
                ForeColor = Color.FromArgb(31, 28, 24),
                AutoSize = false,
                TextAlign = ContentAlignment.MiddleCenter,
                Bounds = new Rectangle(20, 34, 380, 46),
                BackColor = Color.Transparent
            };

            var subtitle = new Label
            {
                Text = "PERSONAL AGENT ATELIER",
                Font = new Font("Segoe UI", 8.5f, FontStyle.Bold),
                ForeColor = Color.FromArgb(168, 128, 66),
                AutoSize = false,
                TextAlign = ContentAlignment.MiddleCenter,
                Bounds = new Rectangle(20, 82, 380, 20),
                BackColor = Color.Transparent
            };

            _statusLabel = new Label
            {
                Text = "正在唤醒本地 Java 21 智能体与 SQLite 记忆引擎…",
                Font = new Font("Microsoft YaHei UI", 9.5f, FontStyle.Regular),
                ForeColor = Color.FromArgb(112, 104, 93),
                AutoSize = false,
                TextAlign = ContentAlignment.MiddleCenter,
                Bounds = new Rectangle(24, 126, 372, 26),
                BackColor = Color.Transparent
            };

            Controls.Add(title);
            Controls.Add(subtitle);
            Controls.Add(_statusLabel);

            _animTimer = new System.Windows.Forms.Timer { Interval = 32 };
            _animTimer.Tick += (s, e) =>
            {
                _pulse = (_pulse + 0.045f) % 1.0f;
                Invalidate(new Rectangle(64, 166, 292, 12));
            };
            _animTimer.Start();
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            base.OnPaint(e);
            var g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;

            using (var borderPen = new Pen(Color.FromArgb(220, 212, 198), 1.5f))
            {
                g.DrawRectangle(borderPen, 1, 1, Width - 3, Height - 3);
            }

            var track = new Rectangle(68, 168, 284, 5);
            using (var trackBrush = new SolidBrush(Color.FromArgb(230, 223, 211)))
            {
                g.FillRectangle(trackBrush, track);
            }
            int barW = 92;
            int barX = track.X + (int)((track.Width - barW) * (0.5 - 0.5 * Math.Cos(_pulse * Math.PI * 2)));
            using (var barBrush = new SolidBrush(Color.FromArgb(196, 89, 54)))
            {
                g.FillRectangle(barBrush, new Rectangle(barX, track.Y, barW, track.Height));
            }
        }

        protected override void Dispose(bool disposing)
        {
            if (disposing)
            {
                _animTimer.Stop();
                _animTimer.Dispose();
            }
            base.Dispose(disposing);
        }
    }

    internal sealed class A1exTrayContext : ApplicationContext
    {
        private const string BaseUrl = "http://127.0.0.1:18789";
        private const string DesktopUrl = BaseUrl + "/?nosplash=1";
        private const string HealthUrl = BaseUrl + "/api/v1/system/health";
        private const string ShutdownUrl = BaseUrl + "/api/v1/system/shutdown";
        private const int BootTimeoutMs = 60000;
        private const int GracefulWaitMs = 12000;

        private readonly string _javaExe;
        private readonly string _jarPath;
        private readonly bool _noWindow;
        private readonly string _shutdownToken;
        private readonly string _logPath;
        private readonly object _logLock = new object();
        private readonly NotifyIcon _trayIcon;
        private readonly JobObjectGuard _jobGuard;
        private readonly EventWaitHandle _openWindowEvent;
        private readonly ManualResetEventSlim _stopListenerEvent = new ManualResetEventSlim(false);
        private readonly SynchronizationContext _uiContext;
        private WarmSplashForm _splash;
        private Process _javaProcess;
        private string _instanceId;
        private volatile bool _serverReady;
        private volatile bool _bootFailed;
        private volatile bool _exiting;
        private int _cleanedUp;

        public A1exTrayContext(string javaExe, string jarPath, bool noWindow)
        {
            _javaExe = javaExe;
            _jarPath = jarPath;
            _noWindow = noWindow;
            _shutdownToken = Guid.NewGuid().ToString("N") + Guid.NewGuid().ToString("N");
            _uiContext = SynchronizationContext.Current ?? new WindowsFormsSynchronizationContext();

            string appData = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "A1ex");
            Directory.CreateDirectory(appData);
            _logPath = Path.Combine(appData, "launcher.log");

            _jobGuard = new JobObjectGuard(AppendLog);

            bool createdEvt;
            _openWindowEvent = new EventWaitHandle(false, EventResetMode.AutoReset, Program.OpenWindowEventName, out createdEvt);

            Icon appIcon = Icon.ExtractAssociatedIcon(Application.ExecutablePath) ?? SystemIcons.Application;

            var menu = new ContextMenuStrip();
            var openItem = new ToolStripMenuItem("打开 A1ex 桌面窗口", null, (s, e) => OpenWindowIfReady());
            openItem.Font = new Font(openItem.Font, FontStyle.Bold);
            menu.Items.Add(openItem);
            menu.Items.Add(new ToolStripMenuItem("在默认浏览器打开", null, (s, e) => Process.Start(new ProcessStartInfo { FileName = DesktopUrl, UseShellExecute = true })));
            menu.Items.Add(new ToolStripMenuItem("查看本地运行日志", null, (s, e) => OpenLogFile()));
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add(new ToolStripMenuItem("优雅退出 A1ex", null, (s, e) => GracefulExit()));

            _trayIcon = new NotifyIcon
            {
                Icon = appIcon,
                Text = "A1ex — 本地个人智能体引擎",
                ContextMenuStrip = menu,
                Visible = true
            };
            _trayIcon.DoubleClick += (s, e) => OpenWindowIfReady();

            if (!_noWindow)
            {
                _splash = new WarmSplashForm(appIcon);
                _splash.Show();
            }

            Task.Run(() => ListenForSecondInstanceSignals());
            Task.Run(() => StartBackendAndOpenWindow());
        }

        private void AppendLog(string line)
        {
            try
            {
                lock (_logLock)
                {
                    File.AppendAllText(_logPath, string.Format("[{0:O}] {1}\r\n", DateTime.Now, line), Encoding.UTF8);
                }
            }
            catch { }
        }

        private void OpenWindowIfReady()
        {
            if (_serverReady)
            {
                AppWindowHelper.OpenDesktopWindow(DesktopUrl);
            }
        }

        private void ListenForSecondInstanceSignals()
        {
            var handles = new WaitHandle[] { _openWindowEvent, _stopListenerEvent.WaitHandle };
            while (!_exiting)
            {
                int idx = WaitHandle.WaitAny(handles);
                if (idx == 1) break; // stop requested
                if (idx == 0 && !_exiting)
                {
                    // Wait briefly if backend is still booting
                    var sw = Stopwatch.StartNew();
                    while (!_serverReady && !_exiting && sw.ElapsedMilliseconds < 15000)
                    {
                        Thread.Sleep(250);
                    }
                    if (_serverReady && !_exiting)
                    {
                        _uiContext.Post(_ => AppWindowHelper.OpenDesktopWindow(DesktopUrl), null);
                    }
                }
            }
        }

        private void StartBackendAndOpenWindow()
        {
            try
            {
                var psi = new ProcessStartInfo
                {
                    FileName = _javaExe,
                    Arguments = string.Format("-jar \"{0}\"", _jarPath),
                    WorkingDirectory = Path.GetDirectoryName(_jarPath),
                    UseShellExecute = false,
                    RedirectStandardOutput = true,
                    RedirectStandardError = true,
                    CreateNoWindow = true,
                    StandardOutputEncoding = Encoding.UTF8,
                    StandardErrorEncoding = Encoding.UTF8
                };
                psi.EnvironmentVariables["A1EX_SHUTDOWN_TOKEN"] = _shutdownToken;

                _javaProcess = new Process { StartInfo = psi, EnableRaisingEvents = true };
                lock (_logLock)
                {
                    File.WriteAllText(_logPath, string.Format("[{0:O}] Starting A1ex backend: {1}\r\n", DateTime.Now, _jarPath), Encoding.UTF8);
                }

                _javaProcess.OutputDataReceived += (s, e) =>
                {
                    if (e.Data == null) return;
                    lock (_logLock) { File.AppendAllText(_logPath, e.Data + "\r\n", Encoding.UTF8); }
                };
                _javaProcess.ErrorDataReceived += (s, e) =>
                {
                    if (e.Data == null) return;
                    lock (_logLock) { File.AppendAllText(_logPath, "[ERR] " + e.Data + "\r\n", Encoding.UTF8); }
                };
                _javaProcess.Exited += (s, e) =>
                {
                    // Only auto-cleanup if backend had already booted cleanly; during boot let StartBackend report failure cleanly
                    if (!_exiting && _serverReady && !_bootFailed)
                    {
                        AppendLog("Owned JVM exited cleanly or externally; cleaning up tray host.");
                        _uiContext.Post(_ => CleanupAndExit(), null);
                    }
                };

                _javaProcess.Start();
                _jobGuard.AssignProcess(_javaProcess);
                _javaProcess.BeginOutputReadLine();
                _javaProcess.BeginErrorReadLine();

                var sw = Stopwatch.StartNew();
                while (sw.ElapsedMilliseconds < BootTimeoutMs)
                {
                    if (_exiting) return;
                    if (_javaProcess.HasExited)
                    {
                        ShowBootFailure("A1ex 后端进程提前退出（退出码 " + _javaProcess.ExitCode + "），可能是 18789 端口已被其他程序占用。请查看日志：" + _logPath);
                        return;
                    }
                    var probe = HealthProbe.Check(HealthUrl, 1200);
                    if (probe != null && probe.IsHealthyA1ex && !_javaProcess.HasExited)
                    {
                        _instanceId = probe.InstanceId;
                        _serverReady = true;
                        AppendLog("A1ex backend ready. instanceId=" + _instanceId);
                        _uiContext.Post(_ =>
                        {
                            CloseSplash();
                            if (!_noWindow)
                            {
                                AppWindowHelper.OpenDesktopWindow(DesktopUrl);
                                _trayIcon.ShowBalloonTip(
                                    2600,
                                    "A1ex 已就绪",
                                    "定时任务与本地记忆引擎已在托盘守护运行；右键托盘图标可随时打开或优雅退出。",
                                    ToolTipIcon.None);
                            }
                        }, null);
                        return;
                    }
                    Thread.Sleep(350);
                }

                ShowBootFailure("等待 A1ex 引擎启动超时（超过 60 秒）。请查看日志：" + _logPath);
            }
            catch (Exception ex)
            {
                ShowBootFailure("启动 A1ex 失败：" + ex.Message);
            }
        }

        private void ShowBootFailure(string message)
        {
            _bootFailed = true;
            AppendLog("[BOOT_FAIL] " + message);
            _uiContext.Post(_ =>
            {
                CloseSplash();
                MessageBox.Show(message, "A1ex 启动失败", MessageBoxButtons.OK, MessageBoxIcon.Error);
                GracefulExit();
            }, null);
        }

        private void CloseSplash()
        {
            if (_splash != null && !_splash.IsDisposed)
            {
                _splash.Close();
                _splash.Dispose();
                _splash = null;
            }
        }

        private void OpenLogFile()
        {
            try
            {
                if (File.Exists(_logPath))
                {
                    Process.Start(new ProcessStartInfo { FileName = "notepad.exe", Arguments = "\"" + _logPath + "\"", UseShellExecute = true });
                }
            }
            catch { }
        }

        private void GracefulExit()
        {
            if (_exiting) return;
            _exiting = true;
            _stopListenerEvent.Set();
            CloseSplash();

            Task.Run(() =>
            {
                try
                {
                    if (_javaProcess != null && !_javaProcess.HasExited)
                    {
                        // Re-verify port still belongs to our own launched instance before sending HTTP shutdown
                        var liveProbe = HealthProbe.Check(HealthUrl, 1200);
                        bool sameInstance = liveProbe != null
                            && liveProbe.IsHealthyA1ex
                            && !string.IsNullOrEmpty(_instanceId)
                            && string.Equals(liveProbe.InstanceId, _instanceId, StringComparison.Ordinal);

                        if (sameInstance)
                        {
                            try
                            {
                                AppendLog("Requesting authenticated graceful shutdown for instanceId=" + _instanceId);
                                var req = (HttpWebRequest)WebRequest.Create(ShutdownUrl);
                                req.Method = "POST";
                                req.Timeout = 3000;
                                req.AllowAutoRedirect = false;
                                req.ContentLength = 0;
                                req.Headers["X-A1ex-Shutdown-Token"] = _shutdownToken;
                                req.Headers["X-A1ex-Instance-Id"] = _instanceId;
                                using (var resp = (HttpWebResponse)req.GetResponse())
                                {
                                    AppendLog("Graceful shutdown accepted with HTTP " + (int)resp.StatusCode);
                                }
                            }
                            catch (Exception ex)
                            {
                                AppendLog("Graceful shutdown HTTP request failed: " + ex.Message);
                            }
                        }
                        else
                        {
                            AppendLog("Skipping HTTP shutdown because port identity did not match owned instanceId.");
                        }

                        if (!_javaProcess.WaitForExit(GracefulWaitMs))
                        {
                            AppendLog("Owned JVM did not exit within " + GracefulWaitMs + "ms; force-killing process PID=" + _javaProcess.Id);
                            try { _javaProcess.Kill(); } catch { }
                        }
                        else
                        {
                            AppendLog("Owned JVM exited gracefully with code " + _javaProcess.ExitCode);
                        }
                    }
                }
                finally
                {
                    _uiContext.Post(_ => CleanupAndExit(), null);
                }
            });
        }

        private void CleanupAndExit()
        {
            if (Interlocked.Exchange(ref _cleanedUp, 1) != 0) return;
            _exiting = true;
            _stopListenerEvent.Set();
            CloseSplash();
            try
            {
                _trayIcon.Visible = false;
                _trayIcon.Dispose();
            }
            catch { }
            try { _openWindowEvent.Dispose(); } catch { }
            try { _stopListenerEvent.Dispose(); } catch { }
            _jobGuard.Dispose();
            ExitThread();
        }
    }

    internal sealed class JobObjectGuard : IDisposable
    {
        private IntPtr _handle;
        private readonly Action<string> _log;

        public JobObjectGuard(Action<string> log)
        {
            _log = log;
            _handle = CreateJobObject(IntPtr.Zero, null);
            if (_handle == IntPtr.Zero)
            {
                LogWarning("CreateJobObject failed, Win32Error=" + Marshal.GetLastWin32Error() + " (running without Job Object fallback).");
                return;
            }

            var info = new JOBOBJECT_EXTENDED_LIMIT_INFORMATION();
            info.BasicLimitInformation.LimitFlags = 0x2000; // JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
            int length = Marshal.SizeOf(typeof(JOBOBJECT_EXTENDED_LIMIT_INFORMATION));
            IntPtr ptr = Marshal.AllocHGlobal(length);
            try
            {
                Marshal.StructureToPtr(info, ptr, false);
                if (!SetInformationJobObject(_handle, 9, ptr, (uint)length))
                {
                    LogWarning("SetInformationJobObject failed, Win32Error=" + Marshal.GetLastWin32Error() + " (closing Job handle).");
                    CloseHandle(_handle);
                    _handle = IntPtr.Zero;
                }
            }
            finally
            {
                Marshal.FreeHGlobal(ptr);
            }
        }

        public void AssignProcess(Process proc)
        {
            if (_handle == IntPtr.Zero || proc == null || proc.HasExited) return;
            if (!AssignProcessToJobObject(_handle, proc.Handle))
            {
                LogWarning("AssignProcessToJobObject failed, Win32Error=" + Marshal.GetLastWin32Error() + " (process may already belong to a nested-restricted job).");
            }
        }

        private void LogWarning(string msg)
        {
            if (_log != null) _log("[JOB_WARN] " + msg);
        }

        public void Dispose()
        {
            if (_handle != IntPtr.Zero)
            {
                CloseHandle(_handle);
                _handle = IntPtr.Zero;
            }
        }

        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        private static extern IntPtr CreateJobObject(IntPtr lpJobAttributes, string lpName);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool SetInformationJobObject(IntPtr hJob, int infoType, IntPtr lpJobObjectInfo, uint cbJobObjectInfoLength);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool AssignProcessToJobObject(IntPtr hJob, IntPtr hProcess);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool CloseHandle(IntPtr hObject);

        [StructLayout(LayoutKind.Sequential)]
        private struct JOBOBJECT_BASIC_LIMIT_INFORMATION
        {
            public long PerProcessUserTimeLimit;
            public long PerJobUserTimeLimit;
            public uint LimitFlags;
            public UIntPtr MinimumWorkingSetSize;
            public UIntPtr MaximumWorkingSetSize;
            public uint ActiveProcessLimit;
            public UIntPtr Affinity;
            public uint PriorityClass;
            public uint SchedulingClass;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct IO_COUNTERS
        {
            public ulong ReadOperationCount;
            public ulong WriteOperationCount;
            public ulong OtherOperationCount;
            public ulong ReadTransferCount;
            public ulong WriteTransferCount;
            public ulong OtherTransferCount;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct JOBOBJECT_EXTENDED_LIMIT_INFORMATION
        {
            public JOBOBJECT_BASIC_LIMIT_INFORMATION BasicLimitInformation;
            public IO_COUNTERS IoInfo;
            public UIntPtr ProcessMemoryLimit;
            public UIntPtr JobMemoryLimit;
            public UIntPtr PeakProcessMemoryUsed;
            public UIntPtr PeakJobMemoryUsed;
        }
    }
}
