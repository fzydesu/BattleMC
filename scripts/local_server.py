"""Start and stop a loopback-only BattleMC dedicated server without remote console access."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import time


def main():
    cli=argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--instance",type=Path,required=True)
    cli.add_argument("action",choices=["run","stop","op","deop","status"])
    cli.add_argument("name",nargs="?")
    args=cli.parse_args()
    folder=args.instance.resolve(strict=True)
    pending=folder/".battlemc-request"
    pid=folder/".battlemc-running"
    if args.action!="run":
        if not pid.exists():
            cli.error("服务未由本脚本启动")
        if args.action=="status":
            print("Java PID",pid.read_text())
            return
        cmd=args.action
        if cmd in ("op","deop"):
            if not re.fullmatch("[A-Za-z0-9_]{1,16}",args.name or ""):
                cli.error("请指定玩家名")
            cmd+=" "+args.name
        with pending.open("x",encoding="ascii") as request:
            request.write(cmd)
        return
    props=(folder/"server.properties").read_text("utf8")
    voice=(folder/"config/voicechat/voicechat-server.properties").read_text("utf8")
    for text,key,value in [(props,"server-ip","127.0.0.1"),(props,"online-mode","true"),
                           (props,"enable-rcon","false"),(voice,"bind_address","127.0.0.1")]:
        if re.findall(r"(?m)^\s*"+key+r"\s*=([^\n]*)",text)!=[value]:
            cli.error("请先核对回环服设置 "+key)
    if (folder/"config/battlemc-broadcast.json").exists():
        cli.error("本机测试服不允许启用导播网络接口")
    if pending.exists():
        cli.error("有未处理的控制指令，请检查 "+str(pending))
    java="java"
    if os.getenv("JAVA_HOME"):
        java=str(Path(os.environ["JAVA_HOME"])/"bin"/("java.exe" if os.name=="nt" else "java"))
    platform="win" if os.name=="nt" else "unix"
    argv=[java,"@user_jvm_args.txt",f"@libraries/net/minecraftforge/forge/1.20.1-47.4.28/{platform}_args.txt","nogui"]
    pid.touch(exist_ok=False)
    try:
        with (folder/"local-console.log").open("ab") as log:
            server=subprocess.Popen(argv,cwd=folder,stdin=subprocess.PIPE,stdout=log,stderr=subprocess.STDOUT)
            pid.write_text(str(server.pid))
            try:
                while server.poll() is None:
                    time.sleep(.5)
                    if pending.is_file():
                        cmd=pending.read_text("ascii").strip()
                        if not cmd:
                            continue
                        pending.unlink()
                        if re.fullmatch(r"stop|(?:op|deop) [A-Za-z0-9_]{1,16}",cmd):
                            server.stdin.write((cmd+"\n").encode("ascii"))
                            server.stdin.flush()
                            if cmd=="stop":
                                server.wait()
                                break
            finally:
                if server.poll() is None:
                    server.stdin.write(b"stop\n")
                    server.stdin.flush()
                    server.wait()
            raise SystemExit(server.returncode)
    finally:
        pid.unlink(missing_ok=True)


if __name__=="__main__":
    main()
