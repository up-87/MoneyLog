-- The terms are kept with line feeds only, as LogLib's texts are and every Log app compares them;
-- a checkout on Windows gave the first version carriage returns.
UPDATE terms_texts SET text = replace(text, E'\r\n', E'\n') WHERE text LIKE E'%\r%';
