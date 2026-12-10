"""Offline regression tests. All shortcut data and keys are synthetic."""
import contextlib
import importlib.util
import io
import json
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

spec = importlib.util.spec_from_file_location("link", Path(__file__).with_name("link-wechat.py"))
link = importlib.util.module_from_spec(spec)
spec.loader.exec_module(link)


def shortcut(name, action, payload):
    return (f"shortLabel={name}, longLabel={name}, pkg=com.tencent.mm "
            f"act=com.tencent.mm.action.{action} PersistableBundle[{{{payload}}}]\n")


class Pairing(unittest.TestCase):
    def test_no_cross_record_match(self):
        other = shortcut("校园e码通", "WX_SHORTCUT", "id=other")
        broken = "shortLabel=趣智校园, longLabel=趣智校园, pkg=com.tencent.mm act=com.tencent.mm.action.WX_SHORTCUT "
        with self.assertRaises(ValueError):
            link.collect(broken + other, "趣智校园", "WX_SHORTCUT")

    def test_separate_packets(self):
        key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        public = key.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
        water = shortcut("趣智校园", "WX_SHORTCUT", "id=shower")
        cards = shortcut("校园e码通", "WX_SHORTCUT", "id=card") + shortcut("嘉兴大学校园卡", "BIZSHORTCUT", "id=school")
        for args, folder, suffix, expected in [
            (["--water"], "campus-water-link", ":water", {"water": {"id": "shower"}}),
            ([], "campus-link", "", {"mini": {"id": "card"}, "biz": {"id": "school"}})
        ]:
            with self.subTest(folder=folder):
                sent = []
                def adb(*cmd, **kw):
                    if cmd[0] == "exec-out":
                        self.assertTrue(cmd[-1].endswith("/" + folder + "/public.der"))
                        return public
                    if cmd[-1] == "shortcut":
                        return (water + cards).encode()
                    self.assertTrue(cmd[-1].endswith("/" + folder + "/in.sealed"))
                    sent.append(kw["input"])
                with patch.object(link, "adb", adb), patch.object(sys, "argv", ["link"] + args), contextlib.redirect_stdout(io.StringIO()):
                    link.main()
                packet, = sent
                aes = AESGCM(key.decrypt(packet[:256], padding.OAEP(mgf=padding.MGF1(hashes.SHA1()), algorithm=hashes.SHA256(), label=None)))
                def read(domain):
                    return aes.decrypt(packet[256:268], packet[268:], (link.pkg + domain).encode())
                self.assertEqual(json.loads(read(suffix)), expected)
                with self.assertRaises(InvalidTag):
                    read("" if suffix else ":water")


if __name__ == "__main__":
    unittest.main()
