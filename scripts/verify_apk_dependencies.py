"""Check APKs for unused TLS helpers and required document, PDF and FTP classes."""
import re
import struct
import sys
import zipfile

UNUSED = (
    "org/bouncycastle/est/jcajce/JcaJceUtils$1",
    "org/apache/commons/net/ftp/FTPSTrustManager",
    "org/apache/commons/net/util/TrustManagerUtils$TrustManager",
    "org/apache/poi/poifs/crypt/dsig/services/TimeStampSimpleHttpClient$UnsafeTrustManager",
)
REQUIRED = (
    "org/apache/commons/net/ftp/FTPClient",
    "org/apache/poi/xssf/usermodel/XSSFWorkbook",
    "org/apache/poi/xwpf/usermodel/XWPFDocument",
    "org/apache/poi/xslf/usermodel/XMLSlideShow",
    "org/bouncycastle/cms/CMSEnvelopedData",
    "com/tom_roush/pdfbox/pdmodel/PDDocument",
)


def defined_classes(dex):
    # Class definitions, not just references to classes missing from the APK.
    def word(offset):
        return struct.unpack_from("<I", dex, offset)[0]

    strings, types = word(60), word(68)
    count, start = word(96), word(100)
    for offset in range(start, start + count * 32, 32):
        index = word(types + 4 * word(offset))
        data = word(strings + 4 * index)
        # DEX string data starts with the UTF-16 length in unsigned LEB128.
        while dex[data] & 0x80:
            data += 1
        data += 1
        yield dex[data:dex.index(b"\0", data)]


def verify(apk):
    classes = set()
    with zipfile.ZipFile(apk) as archive:
        for name in archive.namelist():
            if re.fullmatch(r"classes[0-9]*[.]dex", name):
                classes.update(defined_classes(archive.read(name)))
    errors = ["unexpected " + cls for cls in UNUSED if f"L{cls};".encode() in classes]
    errors += ["missing " + cls for cls in REQUIRED if f"L{cls};".encode() not in classes]
    print(apk, *errors, sep="\n")
    return not errors


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit("Usage: python verify_apk_dependencies.py APK [APK ...]")
    sys.exit(0 if all([verify(path) for path in sys.argv[1:]]) else 1)
