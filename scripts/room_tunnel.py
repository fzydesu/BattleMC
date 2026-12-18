"""Optional frp client for a player-hosted BattleMC room. Requires Python 3.10+ and frpc."""
import argparse
import getpass
import json
from pathlib import Path
import re
import shutil
import socket
import subprocess
import tempfile
import time
import uuid


def valid_port(n):
    if type(n) is not int or not 1024 <= n <= 65535:
        raise ValueError("端口需要在 1024–65535 之间")
    return n


def game_address(port):
    for address in ("127.0.0.1", "::1"):
        try:
            with socket.create_connection((address, valid_port(port)), timeout=2):
                return address
        except OSError:
            continue
    raise ValueError("本地房间未监听，请在游戏中重新检查 /mcmap room status")


def settings(room, host, server_port, public, voice, local_address="127.0.0.1"):
    if local_address not in ("127.0.0.1", "::1"):
        raise ValueError("只允许本机房间")
    if not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9.-]{0,252}", host):
        raise ValueError("请填写中继主机域名或 IPv4 地址")
    key = uuid.UUID(room["room"]).hex[:16]
    lines = [f'serverAddr = "{host}"', f'serverPort = {valid_port(server_port)}',
             'auth.method = "token"', 'transport.tls.enable = true', 'loginFailExit = true']
    targets = [("tcp", valid_port(room["tcp"]), valid_port(public))]
    if voice:
        udp = valid_port(room["udp"])
        targets.append(("udp", udp, udp))
    for kind, local, remote in targets:
        lines += ["", "[[proxies]]", f'name = "battlemc-{key}-{kind}"', f'type = "{kind}"',
                  f'localIP = "{local_address if kind == "tcp" else "127.0.0.1"}"', f"localPort = {local}", f"remotePort = {remote}"]
    return "\n".join(lines) + "\n"


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--instance", type=Path, default=Path(__file__).resolve().parent)
    cli.add_argument("--server", help="已授权的 frps 中继主机")
    cli.add_argument("--server-port", type=int, default=7000)
    cli.add_argument("--public", type=int, default=25566, help="分配给你的外部 TCP 端口")
    cli.add_argument("--voice", action="store_true", help="在同一中继上映射相同编号的 UDP 语音端口")
    cli.add_argument("--frpc", default="frpc")
    cli.add_argument("--preview", action="store_true", help="仅显示配置，不开通外网")
    args = cli.parse_args()
    path = args.instance / "battlemc-room.json"
    if not path.is_file():
        cli.error("请先在单人存档里运行 /mcmap room open，并指定正确的 --instance")
    room = json.loads(path.read_text(encoding="utf8"))
    host = args.server or input("自己的 frps 中继地址（必填） ").strip()
    address = "127.0.0.1" if args.preview else game_address(room["tcp"])
    config = settings(room, host, args.server_port, args.public, args.voice, address)
    if args.preview:
        print(config)
        return
    binary = shutil.which(args.frpc)
    if not binary:
        cli.error("未找到 frpc，请安装 frp 或通过 --frpc 指定完整路径")
    secret = getpass.getpass("frps 令牌（输入不回显） ")
    if not secret:
        cli.error("需要中继令牌")
    with tempfile.TemporaryDirectory(prefix="battlemc-") as folder:
        target = Path(folder) / "frpc.toml"
        target.write_text("auth.token = " + json.dumps(secret,ensure_ascii=False) + "\n" + config,encoding="utf8")
        print(f"等待 frpc 连接成功后，受邀玩家可直连 {host}:{args.public}。按 Ctrl+C 停止。",flush=True)
        process = subprocess.Popen([binary, "-c", str(target)])
        try:
            while process.poll() is None:
                time.sleep(1)
                if not path.exists() or json.loads(path.read_text(encoding="utf8"))["room"] != room["room"]:
                    break
            if process.poll() not in (None,0):
                raise SystemExit(process.returncode)
        finally:
            if process.poll() is None:
                process.terminate()
                process.wait(timeout=10)


if __name__=="__main__":
    try:
        main()
    except KeyboardInterrupt:
        pass
    except (OSError, KeyError, ValueError) as exc:
        raise SystemExit(f"房间穿透失败 · {exc}")
