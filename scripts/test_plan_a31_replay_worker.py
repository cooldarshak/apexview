"""Crash a child fixture while it holds the production player journal lock."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


@unittest.skipUnless(shutil.which("javac") and shutil.which("java"),"JDK required")
class WorkerLease(unittest.TestCase):
    def test_live_worker_is_exclusive_and_kernel_retires_owner_after_exit(self):
        source=Path(__file__).resolve().parents[1]/"app/src/main/java/app/grandvisor/ReplayWorkerLease.java"
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory)
            driver=root/"Owner.java"
            driver.write_text("""
package app.grandvisor;
import java.io.File;
import java.util.concurrent.TimeUnit;
public class Owner {
    public static void main(String[] args) throws Exception {
        try (ReplayWorkerLease owner=ReplayWorkerLease.acquire(new File(args[0]))) {
            if (args.length==2) {
                if (owner==null) throw new AssertionError("missing owner");
                System.out.println("held");
                System.out.flush();
                System.in.read();
                Runtime.getRuntime().halt(37); // Only this fixture process. No finally.
            }
            System.out.println(owner==null ? "busy" : "free");
        }
    }
}
""")
            subprocess.run(["javac","-proc:none","-d",directory,str(source),str(driver)],check=True,timeout=30)
            cmd=["java","-cp",directory,"app.grandvisor.Owner",directory]
            def state():
                return subprocess.check_output(cmd,text=True,timeout=15).strip()
            with subprocess.Popen(cmd+["hold"],text=True,stdin=subprocess.PIPE,stdout=subprocess.PIPE) as child:
                try:
                    self.assertEqual(child.stdout.readline().strip(),"held")
                    self.assertEqual(state(),"busy")
                    child.communicate("x",timeout=15)
                    self.assertEqual(child.returncode,37)
                finally:
                    if child.poll() is None:
                        child.kill()
                    child.wait(timeout=10)
            self.assertEqual(state(),"free")
