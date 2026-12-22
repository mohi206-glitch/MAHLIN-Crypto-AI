using System;
using System.Diagnostics;
using System.IO;
using System.ServiceProcess;
using System.Threading;

sealed class MahlinService : ServiceBase {
    private Process child;
    private volatile bool stopping;
    private readonly object logLock = new object();
    private readonly string data = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.CommonApplicationData), "MAHLIN", "Server");
    public MahlinService() {
        ServiceName = "MAHLINServer";
        CanStop = true;
        CanShutdown = true;
        AutoLog = false;
    }
    private void Log(string line) {
        if (String.IsNullOrWhiteSpace(line)) return;
        lock (logLock) {
            try {
                string log = Path.Combine(data,"service.log");
                if(File.Exists(log) && new FileInfo(log).Length>2*1024*1024) {
                    string old=log+".1";if(File.Exists(old))File.Delete(old);File.Move(log,old);
                }
                File.AppendAllText(log,DateTime.UtcNow.ToString("o")+" "+line+Environment.NewLine);
            } catch(IOException) {} catch(UnauthorizedAccessException) {}
        }
    }
    protected override void OnStart(string[] args) {
        stopping = false;
        Directory.CreateDirectory(data);
        string signal = Path.Combine(data,"service-stop.request");
        if(File.Exists(signal))File.Delete(signal);
        string exe = Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"MAHLIN-Server","MAHLIN-Server.exe");
        var psi = new ProcessStartInfo(exe);
        psi.WorkingDirectory = Path.GetDirectoryName(exe);
        psi.UseShellExecute = false; psi.CreateNoWindow = true;
        psi.RedirectStandardOutput = true; psi.RedirectStandardError = true;
        psi.EnvironmentVariables["MAHLIN_DATA_DIR"] = data;
        psi.EnvironmentVariables["MAHLIN_SERVICE"] = "1";
        psi.EnvironmentVariables["MAHLIN_DASHBOARD_SECRET"] = System.Text.Encoding.UTF8.GetString(System.Security.Cryptography.ProtectedData.Unprotect(File.ReadAllBytes(Path.Combine(data,"dashboard.dpapi")),null,System.Security.Cryptography.DataProtectionScope.LocalMachine));
        child = new Process();child.StartInfo=psi;child.EnableRaisingEvents=true;
        child.OutputDataReceived += delegate(object sender, DataReceivedEventArgs e){Log(e.Data);};
        child.ErrorDataReceived += delegate(object sender, DataReceivedEventArgs e){Log(e.Data);};
        child.Exited += delegate {
            if (!stopping) {
                Log("Backend exited unexpectedly; SCM recovery will restart service.");
                Environment.Exit(1);
            }
        };
        if(!child.Start())throw new InvalidOperationException("Backend did not start.");
        child.BeginOutputReadLine(); child.BeginErrorReadLine();
        Log("Backend started under Windows Service Control Manager.");
    }
    protected override void OnStop() { StopBackend(); }
    protected override void OnShutdown() { StopBackend(); }
    private void StopBackend() {
        stopping = true;
        Process p=child;
        if(p==null)return;
        try {
            try { File.WriteAllText(Path.Combine(data,"service-stop.request"),"stop"); }
            catch (Exception e) { Log("Graceful stop signal failed: "+e.GetType().Name); }
            if(!p.WaitForExit(12000)) {
                Log("Graceful stop timed out; terminating backend. Atomic ledger protects complete writes.");
                p.Kill();p.WaitForExit(3000);
            }
        } catch(InvalidOperationException) {} finally {
            try { p.Dispose(); } catch(InvalidOperationException) {}
            child=null;
        }
        Log("Backend stopped.");
    }
    public static void Main() { ServiceBase.Run(new MahlinService()); }
}
