import unittest
from unittest.mock import patch
import build_rc6 as builder


class BuildTests(unittest.TestCase):
    def fixture(self):
        data = bytearray(builder.SIZE)
        for offset, expected in builder.CHECKS.items():
            data[offset:offset + 4] = expected
        return bytes(data)

    def test_exact_one_byte(self):
        source = self.fixture()
        with patch.object(builder, "RC5_SHA256", builder.digest(source)):
            output = builder.combine(source)
        self.assertEqual(len(output), len(source))
        self.assertEqual([i for i, (a, b) in enumerate(zip(source, output)) if a != b], [builder.CREDIT])
        self.assertEqual(output[builder.CREDIT], 4)

    def test_wrong_hash(self):
        with self.assertRaises(ValueError):
            builder.combine(self.fixture())

    def test_wrong_instruction_even_with_matching_hash(self):
        source = bytearray(self.fixture())
        source[0x25008] = 2
        source = bytes(source)
        with patch.object(builder, "RC5_SHA256", builder.digest(source)):
            with self.assertRaises(ValueError):
                builder.combine(source)

    def test_wrong_size(self):
        source = b""
        with patch.object(builder, "RC5_SHA256", builder.digest(source)):
            with self.assertRaises(ValueError):
                builder.combine(source)


if __name__ == "__main__":
    unittest.main()
