// Every test file gets its own empty data folder, so files never share (or lock) one SQLite database.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
if (!process.env.CAIRN_TEST_SHARED) process.env.DATA_DIR = fs.mkdtempSync(path.join(os.tmpdir(), 'cairn-test-'));
