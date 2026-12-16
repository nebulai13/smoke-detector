"""Tests of gen_strings.py's conversion of the web words (slice 3: the bare `%` of "40 % less").

Run from the repository root (-B: no __pycache__ in the tree):
    python3 -I -B -m unittest discover -s android/tools -p 'test_gen_strings.py'
"""
import importlib.util
import pathlib
import unittest

spec = importlib.util.spec_from_file_location("gen_strings", pathlib.Path(__file__).resolve().parent / "gen_strings.py")
gen = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gen)


class AndroidTextTest(unittest.TestCase):
    def test_a_percent_in_a_formatted_text_is_escaped(self):
        # NBSP before the sign, as the web writes it ("40 % less").
        self.assertEqual("You: %1$d %% less", gen.android_text("You: {{percent}} % less", ["Number"]))

    def test_a_percent_with_a_number_placeholder_and_a_name(self):
        self.assertEqual("%1$s: %2$d %% more", gen.android_text("{{name}}: {{percent, number}} % more", ["Text", "Number"]))

    def test_a_percent_in_a_text_without_arguments_is_refused(self):
        with self.assertRaises(SystemExit):
            gen.android_text("100 % sure", [])

    def test_a_name_said_twice_is_one_argument(self):
        self.assertEqual("To %1$s. %1$s has to accept it.", gen.android_text("To {{name}}. {{name}} has to accept it.", ["Text"]))

    def test_apostrophes_and_quotes_are_escaped_for_aapt(self):
        self.assertEqual("it\\'s \\\"ok\\\" &amp; more", gen.android_text("it's \"ok\" & more", []))

    def test_the_web_files_hold_no_percent_in_a_key_the_app_uses_without_arguments(self):
        # Every key of Text.kt converts without SystemExit: the generator would stop on the first bare `%`.
        entries = gen.read_entries()
        for language in ("en", "de"):
            web = gen.parse_ts(gen.WEB / f"{language}.ts")
            for res, key, args in entries["StringKey"]:
                if key is not None:
                    gen.android_text(web[key], args)
            for res, key, args in entries["PluralKey"]:
                for quantity in ("one", "other"):
                    gen.android_text(web[f"{key}_{quantity}"], args)


if __name__ == "__main__":
    unittest.main()
