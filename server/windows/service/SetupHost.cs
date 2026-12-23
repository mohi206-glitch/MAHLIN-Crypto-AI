using System;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.ServiceProcess;
using System.Text;
using System.Threading;
using System.Windows.Forms;

static class SetupHost {
    private const string ServiceName="MAHLINServer";
    private const string Title="MAHLIN Crypto AI 3.3.0";
    private static readonly string Data=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.CommonApplicationData),"MAHLIN","Server");
    private static readonly string ProgramDir=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles),"MAHLIN Server");
    [STAThread]
    static int Main(string[] args) {
        bool quiet=Array.IndexOf(args,"/quiet")>=0;
        bool uninstall=Array.IndexOf(args,"/uninstall")>=0;
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        string scratch=null;
        try {
            if(uninstall) {
                if(!quiet&&MessageBox.Show("سرویس متوقف و حذف می‌شود. دفتر معاملات و رمز عبور حفظ خواهند شد. ادامه می‌دهید؟",Title,MessageBoxButtons.YesNo,MessageBoxIcon.Question)!=DialogResult.Yes)return 0;
                RunScript(Path.Combine(ProgramDir,"Uninstall-Service.ps1"));
                if(!quiet)MessageBox.Show("سرویس حذف شد. اطلاعات حساب مجازی حفظ شده است.",Title);
                return 0;
            }
            bool installed=false;
            foreach(ServiceController s in ServiceController.GetServices()){using(s){if(s.ServiceName==ServiceName)installed=true;}}
            string description=installed?"نسخه موجود به‌روزرسانی می‌شود؛ دفتر دمو حفظ می‌شود. در ارتقا از نسخه ۲ رمز جدید صادر و ورود خودکار متوقف می‌شود.":"سرور و پنل وب MAHLIN روی ویندوز نصب می‌شوند و سرویس در زمان راه‌اندازی سیستم اجرا خواهد شد.";
            if(!quiet&&MessageBox.Show(description+"\n\nفقط معاملات مجازی؛ هیچ سفارش واقعی انجام نمی‌شود.\nآیا نصب را شروع می‌کنید؟",Title,MessageBoxButtons.YesNo,MessageBoxIcon.Information)!=DialogResult.Yes)return 0;
            if(installed&&quiet)throw new InvalidOperationException("Automatic upgrade requires explicit interactive confirmation.");
            scratch=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles),"MAHLIN-Setup-"+Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(scratch);
            string archive=Path.Combine(scratch,"payload.zip");
            using(Stream res=Assembly.GetExecutingAssembly().GetManifestResourceStream("MAHLIN.Payload")){
                if(res==null)throw new InvalidDataException("Installer payload missing");
                using(FileStream outFile=File.Create(archive))res.CopyTo(outFile);
            }
            string payload=Path.Combine(scratch,"payload");
            ZipFile.ExtractToDirectory(archive,payload);
            if(installed)RunScript(Path.Combine(payload,"Uninstall-Service.ps1"));
            RunScript(Path.Combine(payload,"Install-Service.ps1"));
            // Store the same installer to make service maintenance available without separate downloads.
            File.Copy(Assembly.GetExecutingAssembly().Location,Path.Combine(ProgramDir,"MAHLIN-Setup.exe"),true);
            if(!quiet){
                string secret=System.Text.Encoding.UTF8.GetString(System.Security.Cryptography.ProtectedData.Unprotect(File.ReadAllBytes(Path.Combine(Data,"dashboard.dpapi")),null,System.Security.Cryptography.DataProtectionScope.LocalMachine));
                using(Form form=new Form()){
                    form.Text=Title+" — نصب موفق";form.Width=540;form.Height=330;form.StartPosition=FormStartPosition.CenterScreen;
                    form.Font=new System.Drawing.Font("Segoe UI",11);form.RightToLeft=RightToLeft.Yes;form.RightToLeftLayout=true;
                    var top=new Label();top.Text="سرویس MAHLIN در حال اجراست.\nاز این پس پس از روشن شدن ویندوز خودکار فعال است.";top.AutoSize=false;top.TextAlign=System.Drawing.ContentAlignment.MiddleCenter;top.SetBounds(18,15,490,65);
                    var user=new Label();user.Text="نام کاربری: mahlin";user.SetBounds(18,90,490,26);
                    var passLabel=new Label();passLabel.Text="رمز اختصاصی پنل (خصوصی نگه دارید):";passLabel.SetBounds(18,120,490,28);
                    var pass=new TextBox();pass.Text=secret;pass.ReadOnly=true;pass.RightToLeft=RightToLeft.No;pass.SetBounds(18,152,490,32);
                    var open=new Button();open.Text="باز کردن پنل وب";open.SetBounds(18,213,190,40);open.Click+=delegate{Process.Start("http://127.0.0.1:8787/");form.Close();};
                    var done=new Button();done.Text="پایان";done.SetBounds(320,213,188,40);done.Click+=delegate{form.Close();};
                    form.Controls.AddRange(new Control[]{top,user,passLabel,pass,open,done});form.ShowDialog();
                }
            }
            return 0;
        } catch(Exception e) {
            // Errors contain installer details only; never log or display the dashboard password.
            string log=Path.Combine(Path.GetTempPath(),"MAHLIN-Setup-error.txt");
            try{File.WriteAllText(log,e.ToString());}catch {}
            if(!quiet)MessageBox.Show("نصب یا حذف سرویس انجام نشد.\nگزارش خطا: "+log,Title,MessageBoxButtons.OK,MessageBoxIcon.Error);
            return 1;
        } finally {if(scratch!=null)try{Directory.Delete(scratch,true);}catch(IOException){}catch(UnauthorizedAccessException){}}
    }
    private static void RunScript(string path) {
        if(!File.Exists(path))throw new FileNotFoundException("Installer component missing",path);
        string ps=Path.Combine(Environment.SystemDirectory,"WindowsPowerShell","v1.0","powershell.exe");
        // Execution-policy override is scoped to this single embedded, trusted installer script.
        var psi=new ProcessStartInfo(ps,"-NoProfile -NonInteractive -ExecutionPolicy Bypass -File \""+path+"\"");
        psi.UseShellExecute=false;psi.CreateNoWindow=true;psi.RedirectStandardOutput=true;psi.RedirectStandardError=true;
        using(Process p=new Process()){
            var output=new StringBuilder();
            p.StartInfo=psi;
            p.OutputDataReceived+=delegate(object sender,DataReceivedEventArgs e){if(e.Data!=null)lock(output){output.AppendLine(e.Data);}};
            p.ErrorDataReceived+=delegate(object sender,DataReceivedEventArgs e){if(e.Data!=null)lock(output){output.AppendLine(e.Data);}};
            if(!p.Start())throw new InvalidOperationException("Installer process could not start");
            p.BeginOutputReadLine();p.BeginErrorReadLine();
            p.WaitForExit();
            if(p.ExitCode!=0)throw new InvalidOperationException("Service script failed: "+output.ToString());
        }
    }
}

