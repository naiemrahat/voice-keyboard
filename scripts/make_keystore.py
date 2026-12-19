"""
গোপন বাক্য (SIGN_PASSWORD) থেকে প্রতিবার হুবহু একই সাইনিং সার্টিফিকেট তৈরি করে।
তাই সার্টিফিকেট ফাইল রিপোতে রাখতে হয় না, আর আপডেটগুলো পুরনো অ্যাপের উপর বসে।
ব্যবহার: python make_keystore.py <output.p12>   (SIGN_PASSWORD env-এ থাকতে হবে)
"""
import datetime, hashlib, os, sys
from Crypto.Util.number import getPrime
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID

secret = os.environ["SIGN_PASSWORD"].encode()
if len(secret) < 12:
    sys.exit("SIGN_PASSWORD must be at least 12 characters")


class Det:
    """SHA-256 counter-mode stream: same secret -> same bytes."""
    def __init__(self, seed):
        self.seed, self.n, self.buf = seed, 0, b""

    def __call__(self, k):
        while len(self.buf) < k:
            self.buf += hashlib.sha256(self.seed + self.n.to_bytes(8, "big")).digest()
            self.n += 1
        out, self.buf = self.buf[:k], self.buf[k:]
        return out


rng = Det(hashlib.sha256(b"voice-type-signing-v1|" + secret).digest())
e = 65537
while True:
    p, q = getPrime(1536, randfunc=rng), getPrime(1536, randfunc=rng)
    phi = (p - 1) * (q - 1)
    if p != q and phi % e != 0:
        break
if p < q:
    p, q = q, p
d = pow(e, -1, phi)
key = rsa.RSAPrivateNumbers(
    p=p, q=q, d=d, dmp1=d % (p - 1), dmq1=d % (q - 1), iqmp=pow(q, -1, p),
    public_numbers=rsa.RSAPublicNumbers(e, p * q),
).private_key()

name = x509.Name([
    x509.NameAttribute(NameOID.COMMON_NAME, "Mokit Ahammed Abo Naiem"),
    x509.NameAttribute(NameOID.ORGANIZATIONAL_UNIT_NAME, "Upskill with Naiem"),
    x509.NameAttribute(NameOID.ORGANIZATION_NAME, "Naiem"),
    x509.NameAttribute(NameOID.LOCALITY_NAME, "Dhaka"),
    x509.NameAttribute(NameOID.COUNTRY_NAME, "BD"),
])
serial = int.from_bytes(rng(16), "big") >> 1
cert = (
    x509.CertificateBuilder()
    .subject_name(name).issuer_name(name)
    .public_key(key.public_key())
    .serial_number(serial)
    .not_valid_before(datetime.datetime(2026, 1, 1, tzinfo=datetime.timezone.utc))
    .not_valid_after(datetime.datetime(2058, 1, 1, tzinfo=datetime.timezone.utc))
    .sign(key, hashes.SHA256())   # RSA PKCS#1 v1.5 সই নির্ধারিত, তাই সার্টিফিকেটও হুবহু এক
)
data = pkcs12.serialize_key_and_certificates(
    b"voicetype", key, cert, None, serialization.BestAvailableEncryption(secret))
open(sys.argv[1], "wb").write(data)
print("certificate sha256:", cert.fingerprint(hashes.SHA256()).hex())
