import sys, json, base64, os
sys.path.insert(0, '/tmp/pyBYD/src')
from http.server import BaseHTTPRequestHandler, HTTPServer
from pybyd._crypto.bangcle import BangcleCodec
from pybyd._crypto.aes import aes_encrypt_hex, aes_decrypt_utf8
from pybyd._crypto.hashing import md5_hex, pwd_login_key, sha1_mixed, compute_checkcode
from pybyd._crypto.signing import build_sign_string

codec = BangcleCodec()
PASSWORD = "pass1234"
PIN = "123456"
SIGN_TOKEN = "SIGNTOKEN"
ENCRY_TOKEN = "ENCRYTOKEN"
USER_ID = "u1"
content_key = md5_hex(ENCRY_TOKEN)
sign_key = md5_hex(SIGN_TOKEN)

def outer_ok(data):
    # data: dict sent by client (decoded outer)
    return data

class H(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def enc(self, d):
        return codec.encode_envelope(json.dumps(d, separators=(',', ':'), ensure_ascii=False))

    def reply(self, outer):
        body = {"response": self.enc(outer)}
        b = json.dumps(body).encode()
        self.send_response(200)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(b)))
        self.end_headers()
        self.wfile.write(b)

    def do_GET(self):
        if self.path == '/cmdcount':
            counts = getattr(self.server, 'cmd_counts', {})
            b = json.dumps({"counts": counts, "logins": getattr(self.server, 'login_counts', {})}).encode()
            self.send_response(200)
            self.send_header('Content-Type', 'application/json')
            self.send_header('Content-Length', str(len(b)))
            self.end_headers()
            self.wfile.write(b)
        else:
            self.send_response(404)
            self.end_headers()

    def do_POST(self):
        n = int(self.headers.get('Content-Length', 0))
        raw = self.rfile.read(n).decode()
        req = json.loads(raw)
        outer = json.loads(codec.decode_envelope(req['request']).decode())
        path = self.path
        if path == '/app/account/login':
            assert outer['functionType'] == 'pwdLogin', outer
            logins = self.server.login_counts
            logins[outer['identifier']] = logins.get(outer['identifier'], 0) + 1
            if outer['identifier'] == 'wrong@example.com':
                self.reply({"code": "3002", "message": "bad password (test)"})
                return
            # verify checkcode
            cc = outer.pop('checkcode')
            assert compute_checkcode(outer) == cc, 'checkcode mismatch'
            inner = json.loads(aes_decrypt_utf8(outer['encryData'], pwd_login_key(PASSWORD)))
            # verify sign
            sign_fields = {**inner, 'countryCode': outer['countryCode'], 'functionType': 'pwdLogin',
                           'identifier': outer['identifier'], 'identifierType': outer['identifierType'],
                           'language': outer['language'], 'reqTimestamp': outer['reqTimestamp']}
            expect = sha1_mixed(build_sign_string(sign_fields, md5_hex(PASSWORD)))
            assert expect == outer['sign'], 'login sign mismatch'
            tok = {"userId": USER_ID, "signToken": SIGN_TOKEN, "encryToken": ENCRY_TOKEN, "refreshToken": "RT"}
            rd = aes_encrypt_hex(json.dumps({"token": tok}), pwd_login_key(PASSWORD))
            self.reply({"code": "0", "message": "ok", "respondData": rd})
            return
        # token-authed
        try:
            cc = outer.pop('checkcode')
            assert compute_checkcode(outer) == cc, 'checkcode mismatch'
        except Exception as e:
            print('checkcode err', e, file=sys.stderr)
            self.reply({"code": "9999", "message": "bad checkcode"})
            return
        inner = json.loads(aes_decrypt_utf8(outer['encryData'], content_key))
        sign_fields = {**inner, 'countryCode': outer['countryCode'], 'identifier': outer['identifier'],
                       'imeiMD5': outer['imeiMD5'], 'language': outer['language'], 'reqTimestamp': outer['reqTimestamp']}
        if 'userType' in outer:
            sign_fields['userType'] = outer['userType']
        expect = sha1_mixed(build_sign_string(sign_fields, sign_key))
        if expect != outer['sign']:
            print('SIGN MISMATCH', path, file=sys.stderr)
            self.reply({"code": "9998", "message": "bad sign"})
            return
        if path == '/app/account/getAllListByUserId':
            data = [{"vin": "LC0TESTVIN0000001", "energyType": 1, "modelName": "Sealion 7"}]
            self.reply({"code": "0", "respondData": aes_encrypt_hex(json.dumps(data), content_key)})
        elif path == '/vehicleInfo/vehicle/vehicleRealTimeRequest':
            data = {"requestSerial": "S1", "onlineState": 1, "elecPercent": 77, "enduranceMileage": 350,
                    "time": 12345, "leftFrontDoorLock": 2, "rightFrontDoorLock": 2, "leftRearDoorLock": 2,
                    "rightRearDoorLock": 2, "tempInCar": 21}
            self.reply({"code": "0", "respondData": aes_encrypt_hex(json.dumps(data), content_key)})
        elif path == '/vehicleInfo/vehicle/vehicleRealTimeResult':
            data = {"requestSerial": "S1", "onlineState": 1, "elecPercent": 77, "enduranceMileage": 350,
                    "time": 12345, "leftFrontDoorLock": 2, "rightFrontDoorLock": 2, "leftRearDoorLock": 2,
                    "rightRearDoorLock": 2, "tempInCar": 21}
            self.reply({"code": "0", "respondData": aes_encrypt_hex(json.dumps(data), content_key)})
        elif path == '/control/getGpsInfo':
            data = {"requestSerial": "G1"}
            self.reply({"code": "0", "respondData": aes_encrypt_hex(json.dumps(data), content_key)})
        elif path == '/control/getGpsInfoResult':
            data = {"requestSerial": "G1", "res": "2", "data": {"latitude": 37.5, "longitude": 127.0}}
            self.reply({"code": "0", "respondData": aes_encrypt_hex(json.dumps(data), content_key)})
        elif path == '/vehicle/vehicleswitch/verifyControlPassword':
            assert inner.get('commandPwd') == md5_hex(PIN), inner
            self.reply({"code": "0", "respondData": aes_encrypt_hex(json.dumps({"ok": True}), content_key)})
        elif path == '/control/remoteControl':
            print('CMD', inner.get('commandType'), inner.get('controlParamsMap'), file=sys.stderr)
            fail = set(x for x in os.environ.get('FAIL_COMMANDS', '').split(',') if x)
            counts = getattr(self.server, 'cmd_counts', None)
            if counts is None:
                counts = {}
                self.server.cmd_counts = counts
            ct = inner.get('commandType')
            counts[ct] = counts.get(ct, 0) + 1
            self.server.last_cmd = inner.get('commandType')
            if inner.get('commandType') in fail:
                data = {"requestSerial": "C1", "controlState": 2, "message": "failed (test)"}
            else:
                data = {"requestSerial": "C1", "controlState": 0}
            self.reply({"code": "0", "respondData": aes_encrypt_hex(json.dumps(data), content_key)})
        elif path == '/control/remoteControlResult':
            ct = inner.get('commandType')
            if self.server.poll_drops.get(ct, 0) > 0:
                self.server.poll_drops[ct] -= 1
                self.close_connection = True  # drop the connection without a reply
                return
            if getattr(self.server, 'poll_expired_left', 0) > 0:
                self.server.poll_expired_left -= 1
                self.reply({"code": "1002", "message": "session expired (test)"})
                return
            data = {"requestSerial": "C1", "controlState": 1}
            self.reply({"code": "0", "respondData": aes_encrypt_hex(json.dumps(data), content_key)})
        else:
            self.reply({"code": "404", "message": "unknown " + path})

if __name__ == '__main__':
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 18999
    srv = HTTPServer(('127.0.0.1', port), H)
    srv.poll_expired_left = int(os.environ.get('POLL_EXPIRED_ONCE', '0'))
    srv.cmd_counts = {}
    srv.login_counts = {}
    # A client may silently retry a dropped POST once, so 2 drops = 1 visible error.
    srv.poll_drops = {'FINDCAR': 1000, 'CLOSETRUNK': 2}
    srv.serve_forever()
