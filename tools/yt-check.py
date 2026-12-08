import asyncio, http.server, threading, functools
from playwright.async_api import async_playwright
HTML = """<!doctype html><html><body><div id=p></div><script>
var R=[];var ids=%s;var k=0,pl;
var t=document.createElement('script');t.src='https://www.youtube.com/iframe_api';document.head.appendChild(t);
function onYouTubeIframeAPIReady(){pl=new YT.Player('p',{videoId:ids[0],playerVars:{autoplay:1,mute:1,playsinline:1},
events:{onStateChange:function(e){if(e.data==1){R.push(ids[k]+' OK');nx();}},onError:function(e){R.push(ids[k]+' ERR '+e.data);nx();}}});}
function nx(){k++;if(k<ids.length)pl.loadVideoById(ids[k]);else window.DONE=1;}
</script></body></html>"""
IDS = ["M7lc1UVf-VE","NdiYz20K27Q","eO3vvdInW5c","dQw4w9WgXcQ"]
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        b=(HTML % IDS).encode(); self.send_response(200); self.send_header('Content-Type','text/html'); self.end_headers(); self.wfile.write(b)
    def log_message(self,*a): pass
srv=http.server.HTTPServer(('127.0.0.1',8765),H); threading.Thread(target=srv.serve_forever,daemon=True).start()
async def main():
    async with async_playwright() as p:
        b=await p.chromium.launch(args=["--autoplay-policy=no-user-gesture-required"])
        pg=await b.new_page()
        await pg.goto("http://localhost:8765/")
        for _ in range(60):
            await asyncio.sleep(1)
            if await pg.evaluate("window.DONE===1"): break
        print("\n".join(await pg.evaluate("R")))
        await b.close()
asyncio.run(main())
