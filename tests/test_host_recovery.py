"""Isolated Windows integration tests for the actual --serve --loopback CLI."""
import concurrent.futures
import ctypes
import http.client
import json
import os
from pathlib import Path
import secrets
import socket
import ssl
import subprocess
import sys
import tempfile
import time
import unittest
import hashlib
import zipfile
from unittest.mock import Mock,patch

HERE=Path(__file__).resolve().parent
ROOT=HERE.parent/"Host"
sys.path.insert(0,str(ROOT))
import dolos_control as control
import spiel_fenster as sf
assert Path(control.__file__).parent==ROOT and Path(sf.__file__).parent==ROOT
# Disable unrelated workers in the server subprocess. No live profiles,
# real client credentials, or external network access are required.
FIXTURE='''
from pathlib import Path
import os,sys
try:
    import dolos_control as control
    assert (Path(os.environ["LOCALAPPDATA"])/"test-only").exists()
    def configure(frame,event,arg):
        if event=="call" and frame.f_code.co_name=="serve":
            for name in ("worker","store_worker","catalog_worker"):
                frame.f_globals[name]=lambda:None
            sys.setprofile(None)
    sys.setprofile(configure)
except Exception:
    import traceback
    traceback.print_exc()
    os._exit(27)
'''

class Service(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory(dir=HERE)
        self.addCleanup(tmp.cleanup)
        self.base=Path(tmp.name)
        (self.base/"test-only").touch()
        (self.base/"sitecustomize.py").write_text(FIXTURE,encoding="utf-8")
        data=self.base/"Dolos/Control"
        data_patch=patch.object(control,"DATA",data)
        data_patch.start();self.addCleanup(data_patch.stop)
        self.pin,_=control.open_pairing()
        self.ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        self.ctx.check_hostname=False
        self.ctx.load_verify_locations(cafile=str(data/"host.pem"))
        with socket.socket() as probe:
            probe.bind(("127.0.0.1",0));self.port=probe.getsockname()[1]
        self.start_server()
        self.token=None
        self.assertEqual(self.call("/ping")[0],401)
        self.assertEqual(self.call("/pair",{"pin":"x"})[0],403)
        code,payload=self.call("/pair",{"pin":self.pin})
        self.assertEqual(code,200)
        self.token=payload["token"]
        self.assertEqual(self.call("/ping"),(200,{"ok":True}))
        self.assertEqual(self.call("/ping",token="wrong")[0],401)

    def start_server(self):
        env=dict(os.environ,LOCALAPPDATA=str(self.base),PYTHONPATH=os.pathsep.join(map(str,(self.base,ROOT))))
        self.log=(self.base/"test.log").open("ab")
        self.child=subprocess.Popen([sys.executable,"-B","-X","utf8",str(ROOT/"dolos_control.py"),
                                     "--serve","--loopback","--port",str(self.port)],
                                    cwd=ROOT,env=env,stdout=self.log,stderr=self.log,
                                    creationflags=subprocess.CREATE_NO_WINDOW)
        self.addCleanup(self.stop_server)
        for _ in range(70):
            if self.child.poll() is not None:break
            if control.control_ready(self.port):return
            time.sleep(.05)
        self.fail((self.base/"test.log").read_text(errors="replace")[-2000:] or "No TLS ready response")

    def stop_server(self):
        if self.child.poll() is None:
            self.child.terminate()
            self.child.wait(timeout=5)
        self.log.close()

    def call(self,path,body=None,token=None):
        headers={}
        token=self.token if token is None else token
        if token:headers["Authorization"]="Bearer "+token
        conn=http.client.HTTPSConnection("127.0.0.1",self.port,context=self.ctx,timeout=2)
        try:
            conn.request("GET" if body is None else "POST",path,None if body is None else json.dumps(body),headers=headers)
            reply=conn.getresponse()
            return reply.status,json.loads(reply.read())
        finally:conn.close()

    def test_idle_socket_and_restart(self):
        with socket.create_connection(("127.0.0.1",self.port),5) as bare:
            with self.ctx.wrap_socket(socket.create_connection(("127.0.0.1",self.port),5)) as partial:
                partial.sendall(b"POST /pair HTTP/1.0\r\nContent-Length: 100\r\n\r\n{")
                with concurrent.futures.ThreadPoolExecutor(5) as pool:
                    codes=list(pool.map(lambda _:self.call("/ping")[0],range(15)))
                self.assertEqual(codes,[200]*15)
                self.assertTrue(control.control_ready(self.port))
                try:self.assertEqual(bare.recv(1),b"")
                except ConnectionResetError:pass
        self.assertEqual(self.call("/status")[0],200)
        self.assertEqual(self.call("/pair",[])[0],400)
        pin=(control.DATA/"host.pem").read_bytes()
        self.stop_server();self.start_server()
        self.assertEqual(self.call("/ping"),(200,{"ok":True}))
        self.assertEqual((control.DATA/"host.pem").read_bytes(),pin)

    def test_paired_boot_metadata_stream_and_rejection(self):
        folder=control.DATA/"boot"
        self.assertEqual(self.call("/boot/latest",token="wrong")[0],401)
        self.assertEqual(self.call("/boot/latest"),(404,{}))
        folder.mkdir()
        target=folder/"intro.mp4"
        target.write_bytes(b"")
        self.assertEqual(self.call("/boot/latest"),(404,{}))
        target.write_bytes(b"plain unrelated text")
        self.assertEqual(self.call("/boot/latest"),(404,{}))
        fixture=b"\0\0\0\x18ftypisom"+bytes(256*1024+15)
        target.write_bytes(fixture)
        with target.open("ab") as stream:stream.truncate(128*1024*1024+1)
        self.assertEqual(self.call("/boot/latest"),(404,{}))
        target.write_bytes(fixture)
        sha=hashlib.sha256(fixture).hexdigest()
        self.assertEqual(self.call("/boot/latest"),(200,{"size":len(fixture),"sha256":sha}))
        for invalid in ("../host.pem","%2e%2e/host.pem","intro.mp4","latest/","latest?list","0"*64,sha+"/extra"):
            self.assertEqual(self.call("/boot/"+invalid),(404,{}))
        self.assertEqual(self.call("/boot/"+sha,token="wrong")[0],401)
        self.assertEqual(self.call("/boot/latest",{})[0],404)
        conn=http.client.HTTPSConnection("127.0.0.1",self.port,context=self.ctx,timeout=3)
        try:
            conn.request("GET","/boot/"+sha,headers={"Authorization":"Bearer "+self.token})
            reply=conn.getresponse()
            self.assertEqual(reply.status,200)
            self.assertEqual(reply.getheader("Content-Type"),"video/mp4")
            self.assertEqual(int(reply.getheader("Content-Length")),len(fixture))
            self.assertEqual(reply.read(),fixture)
        finally:conn.close()
        target.write_bytes(fixture+b"new")
        self.assertEqual(self.call("/boot/"+sha),(404,{}))

    def test_paired_updates_and_missing_release(self):
        import app_update
        import struct
        # Minimal binary manifest version attribute, no runnable code.
        def chunk(kind,payload,header=8):
            return struct.pack("<HHI",kind,header,8+len(payload))+payload
        for channel,version in (("updates",11),("remote-updates",12)):
            path="/"+channel+"/"
            self.assertEqual(self.call(path+"latest",token="wrong")[0],401)
            self.assertEqual(self.call(path+"latest"),(200,{"version":0}))
            resources=chunk(0x180,struct.pack("<I",0x0101021b))
            attr=struct.pack("<IIIII",0,0,0,0,version)
            tag=chunk(0x102,struct.pack("<IIHHHHHH",0,0,20,20,1,0,0,0)+attr)
            source=self.base/(channel+".apk")
            with zipfile.ZipFile(source,"w") as archive:
                archive.writestr("AndroidManifest.xml",chunk(3,resources+tag))
            expected={"version":version,"size":source.stat().st_size,"sha256":hashlib.sha256(source.read_bytes()).hexdigest()}
            self.assertEqual(app_update.publish(source,control.DATA/channel),expected)
            self.assertEqual(self.call(path+"latest"),(200,expected))
            self.assertEqual(self.call(path+"0"*64)[0],404)
            self.assertEqual(self.call(path+expected["sha256"],token="wrong")[0],401)
            conn=http.client.HTTPSConnection("127.0.0.1",self.port,context=self.ctx,timeout=3)
            try:
                conn.request("GET",path+expected["sha256"],headers={"Authorization":"Bearer "+self.token})
                reply=conn.getresponse()
                self.assertEqual(reply.status,200)
                self.assertEqual(reply.read(),source.read_bytes())
            finally:conn.close()

    def test_broken_certificate_is_not_replaced(self):
        key=control.DATA/"key.pem"
        cert=control.DATA/"host.pem"
        before=cert.read_bytes()
        key.unlink()
        with self.assertRaises(RuntimeError):control.certificate()
        self.assertEqual(cert.read_bytes(),before)
        self.assertFalse(key.exists())

class MediaScope(unittest.TestCase):
    def test_only_direct_private_lan_or_dedicated_loopback(self):
        def allowed(src,dst="192.168.2.7",listener="0.0.0.0"):
            return control.boot_on_lan(dst,src,listener)
        with patch.object(control,"private_lan_interfaces",return_value=["192.168.2.7/24 192.168.2.1"]):
            self.assertTrue(allowed("192.168.2.42"))
            for peer in ("192.168.2.7","192.168.2.1","192.168.2.0","192.168.2.255","192.168.3.8",
                         "100.72.6.1","172.20.2.5","10.0.0.8","127.0.0.1","1.1.1.1","::1","invalid"):
                self.assertFalse(allowed(peer),peer)
            self.assertFalse(allowed("192.168.2.42","192.168.2.9"))
            self.assertFalse(allowed("127.0.0.1","127.0.0.1"))
            self.assertTrue(allowed("127.0.0.1","127.0.0.1","127.0.0.1"))
        with patch.object(control,"private_lan_interfaces",side_effect=OSError):
            self.assertFalse(allowed("192.168.2.42"))
        with patch.object(control,"private_lan_interfaces",return_value=[]):
            self.assertFalse(allowed("192.168.2.42"))

class Lookup(unittest.TestCase):
    def test_custom_window_when_steam_unavailable(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory=Path(tmp).resolve()
            tile=directory/"tiles.json"
            entry={"name":"Test","exe":str(directory/"start.exe"),"window_exe":str(directory/"surface.exe")}
            tile.write_text(json.dumps([entry]),encoding="utf-8-sig")
            for error in (FileNotFoundError(),ValueError(),SyntaxError()):
                with patch.object(sf,"steam_path",side_effect=error),patch.object(sf,"CUSTOM",tile),\
                     patch.object(sf,"targets",{}),patch.object(sf,"window_targets",{}),patch.object(sf,"last",0):
                    key=hashlib.sha256(b"Test").hexdigest()[:24]
                    self.assertEqual(sf.targets_now()[key],(directory/"start.exe",False))
                    self.assertEqual(sf.window_targets[key],directory/"surface.exe")

class Supervision(unittest.TestCase):
    def test_dolos_pc_cmd(self):
        # Execute the shipped command file and its real gui()/read_status() paths.
        # Suppress the native UI, external network and service start in this child only.
        with tempfile.TemporaryDirectory(dir=HERE) as tmp:
            path=Path(tmp);data=path/"Dolos/Control"
            data.mkdir(parents=True)
            (data/"clients.json").write_text(json.dumps([control.digest(secrets.token_urlsafe())]))
            for name in ("host.pem","key.pem"):(data/name).touch()
            (path/"sitecustomize.py").write_text(r'''
import ctypes,json,os,sys,time
from pathlib import Path
from unittest.mock import Mock
try:
    import tkinter as tk
    win=Mock()
    win.winfo_width.return_value=900
    win.winfo_children.return_value=[]
    win.winfo_exists.return_value=True
    scheduled=[]
    def after(ms,fn,*args):
        if fn.__name__=="collect":scheduled.append(fn)
    win.after.side_effect=after
    for kind in ("Tk","Frame","Canvas","Button","Label","StringVar","PhotoImage"):
        setattr(tk,kind,Mock(return_value=win))
    import dolos_control as control,pc_status
    base=Path(os.environ["LOCALAPPDATA"])
    assert control.DATA==base/"Dolos/Control"
    ctypes.windll.shell32.IsUserAnAdmin=Mock(return_value=False)
    control.control_ready=Mock(return_value=False)
    pc_status.reachable=Mock(return_value=False)
    pc_status.apollo_port=Mock(return_value=47989)
    control.socket.socket=Mock()
    control.socket.socket.return_value.__enter__=Mock(return_value=Mock(connect_ex=Mock(return_value=10061)))
    control.socket.socket.return_value.__exit__=Mock(return_value=False)
    control.subprocess.Popen=Mock()
    def loop():
        for _ in range(150):
            if scheduled:scheduled.pop(0)()
            if control.subprocess.Popen.called and not scheduled:break
            time.sleep(.01)
        control.subprocess.Popen.assert_called_once()
        args=control.subprocess.Popen.call_args.args[0]
        assert Path(args[1]).resolve()==Path.cwd()/"dolos_control.py" and args[-1]=="--serve"
        assert win.title.call_args.args[0]=="Dolos · Spiel-PC"
        assert not (control.DATA/"pair.json").exists()
        (base/"passed").write_text("paired GUI would restart local --serve")
    win.mainloop.side_effect=loop
except Exception:
    import traceback
    traceback.print_exc()
    os._exit(27)
''',encoding="utf-8")
            env=dict(os.environ,LOCALAPPDATA=str(path),PYTHONDONTWRITEBYTECODE="1",
                     PYTHONPATH=os.pathsep.join(map(str,(path,ROOT))))
            result=subprocess.run([os.environ["ComSpec"],"/d","/c","Dolos-PC.cmd"],cwd=ROOT,
                                  creationflags=subprocess.CREATE_NO_WINDOW,capture_output=True,env=env,timeout=10)
            self.assertEqual(result.returncode,0,result.stderr.decode("utf8","replace"))
            self.assertTrue((path/"passed").exists())

    def test_bounded_retries_and_clean_exit(self):
        with patch.object(control.subprocess,"run",return_value=Mock(returncode=1)) as run,patch.object(control.time,"sleep"):
            control.supervise();self.assertEqual(run.call_count,5)
            run.reset_mock();run.return_value=Mock(returncode=0)
            control.supervise();run.assert_called_once()

    def test_paired_gui_restart_only(self):
        with tempfile.TemporaryDirectory(dir=HERE) as tmp,patch.object(control,"DATA",Path(tmp)),\
             patch.object(control,"_restart_after",0),patch.object(control,"control_ready",return_value=False),\
             patch.object(ctypes.windll.shell32,"IsUserAnAdmin",return_value=False),\
             patch.object(control.socket,"socket") as sock,patch.object(control.subprocess,"Popen") as start:
            sock.return_value.__enter__.return_value.connect_ex.return_value=10061
            control.ensure_running()
            start.assert_not_called()
            for name in ("host.pem","key.pem"):(Path(tmp)/name).touch()
            control.write("clients.json",[control.digest(secrets.token_urlsafe())])
            control.ensure_running();control.ensure_running()
            start.assert_called_once()
            self.assertEqual(start.call_args.args[0][-1],"--serve")
            self.assertFalse((Path(tmp)/"pair.json").exists())

if __name__=="__main__":unittest.main(verbosity=2)
