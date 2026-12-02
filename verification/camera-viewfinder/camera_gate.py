"""Seed and verify the compact retail GUI probe against the real Phone service on loopback."""
import sys, uuid, tempfile, pathlib, threading, base64, io, json, hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
root = pathlib.Path.cwd()
sys.path[:0] = [str(root / 'dusmp-network-service'), str(root / 'dusmp-network-service/.deps')]
from PIL import Image, ImageDraw
from dusmp_service.phone import Phone

class GalleryGate:

    def __init__(self, game):
        self.tmp = tempfile.TemporaryDirectory()
        self.phone = Phone(pathlib.Path(self.tmp.name))
        self.phone.open_pool()
        self.lock = threading.Lock()
        self.player = ''
        self.peer = str(uuid.uuid4())
        self.sent = []
        self.room = ''
        self.peerasset = ''
        self.sticker = ''
        self.owner = ''
        image = Image.new('RGB', (90, 60), '#4a937a')
        d = ImageDraw.Draw(image)
        d.rectangle((12, 10, 78, 50), fill='#c9a067')
        d.polygon([(15, 41), (40, 12), (69, 41)], fill='#4c6981')
        d.ellipse((63, 4, 80, 21), fill='#ffd2a1')
        stream = io.BytesIO()
        image.save(stream, 'PNG')
        self.picture = base64.b64encode(stream.getvalue()).decode()
        (game / 'camera-import.png').write_bytes(stream.getvalue())
        self.exposures = []
        ctx = self

        class Http(BaseHTTPRequestHandler):

            def do_POST(self):
                try:
                    assert self.headers['Authorization'] == 'Bearer local-only-hats-gallery'
                    q = json.loads(self.rfile.read(int(self.headers['content-length'])))
                    with ctx.lock:
                        if self.path.endswith('/prints'):
                            r = ctx.phone.prepare_print(self.headers['X-Player-UUID'], q['asset'])
                        elif 'items' in q:
                            r = {'items': [{'id': i['id'], 'result': ctx.request(i['player'], i['name'], i['poll'])} for i in q['items']]}
                        else:
                            r = ctx.request(self.headers['X-Player-UUID'], self.headers['X-Player-Name'], q)
                    self.send_response(200)
                except Exception as e:
                    import traceback
                    traceback.print_exc()
                    self.send_response(503)
                    r = {'error': str(e)}
                b = json.dumps(r).encode()
                self.send_header('Content-type', 'application/json')
                self.send_header('Content-Length', str(len(b)))
                self.end_headers()
                self.wfile.write(b)

            def do_GET(self):
                assert self.headers['Authorization'] == 'Bearer local-only-hats-gallery'
                data = ctx.phone.printed_file(self.path.rsplit('/', 1)[1]).read_bytes()
                self.send_response(200)
                self.send_header('Content-type', 'image/webp')
                self.send_header('X-Content-SHA256', hashlib.sha256(data).hexdigest())
                self.send_header('Content-Length', str(len(data)))
                self.end_headers()
                self.wfile.write(data)

            def log_message(self, *a):
                pass
        self.server = ThreadingHTTPServer(('127.0.0.1', 0), Http)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        (game / 'config').mkdir(exist_ok=True)
        (game / 'config/dusmp-network-service.properties').write_text('enabled=true\nendpoint=http://127.0.0.1:' + str(self.server.server_address[1]) + '\ntoken=local-only-hats-gallery\n')

    def act(self, who, name, action, **kw):
        return self.phone.execute(who, name, '', {'action': action, 'op': str(uuid.uuid4()), **kw})

    def request(self, who, name, q):
        if not self.player:
            self.player = who
            self.owner = name
            self.room = self.act(self.peer, 'River', 'dm', number=self.act(who, name, 'home')['number'])['thread']
            self.act(who, name, 'upload', type='photo', title='First landscape', data=self.picture)
            self.peerasset = self.act(self.peer, 'River', 'upload', type='photo', title='River landscape', data=self.picture)['asset']
            self.act(self.peer, 'River', 'send', thread=self.room, text='For your gallery', asset=self.peerasset)
        r = self.phone.execute(who, name, '', q)
        if q['action'] == 'upload' and q.get('title') == 'Camera photo':
            photo = Image.open(io.BytesIO(base64.b64decode(q['data']))).convert('RGB')
            assert photo.width > 200 and photo.height > 150 and (len(photo.getcolors(photo.width * photo.height)) > 7)
            self.exposures.append((r['asset'], photo.size))
        if q['action'] == 'crop':
            self.sticker = r['asset']
            assert q['asset'] == self.peerasset
        if q['action'] == 'send':
            self.sent.append(q.copy())
        return r

    def verify(self):
        assert len(self.exposures) == 2 and len(set((x[0] for x in self.exposures))) == 2
        print('Two WebP exposures:', self.exposures)
        assert self.sticker and len(self.sent) == 1
        message = self.sent[0]
        assert message['asset'] == self.sticker and message['thread'] == self.room and (message['text'] == 'Saving the view')
        print('GALLERY SERVICE confirmed source photo from River, reusable independent crop, sent to original DM with draft text')

    def close(self):
        self.server.shutdown()
        self.server.server_close()
        self.phone.close_pool()
        self.tmp.cleanup()
