import sys, json
sys.path.insert(0, '/tmp/pyBYD/src')
from pybyd._crypto.bangcle import BangcleCodec
from pybyd._crypto.hashing import md5_hex, pwd_login_key, sha1_mixed, compute_checkcode
from pybyd._crypto.signing import build_sign_string
from pybyd._crypto.aes import aes_encrypt_hex, aes_decrypt_utf8

codec = BangcleCodec()
pt = '{"hello":"world","한글":"테스트","n":123}'
env = codec.encode_envelope(pt)
dec = codec.decode_envelope(env)
assert dec.decode() == pt
fields = {"b":"2","a":"1","countryCode":"KR","language":"ko"}
sign = sha1_mixed(build_sign_string(fields, "pwd123"))
payload = {"countryCode":"KR","encryData":"ABCD","identifier":"a@b.c","reqTimestamp":"1700000000000"}
check = compute_checkcode(payload)
aes = aes_encrypt_hex('{"x":1}', md5_hex("secret"))
out = {
  "plaintext": pt,
  "envelope": env,
  "md5": md5_hex("ABC"),
  "pwdKey": pwd_login_key("password123"),
  "sha1mixed": sign,
  "checkcode": check,
  "aes": aes,
  "aesKey": md5_hex("secret"),
}
print(json.dumps(out, ensure_ascii=False))
