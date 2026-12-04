ALTER TABLE users ADD COLUMN IF NOT EXISTS username VARCHAR(100);

UPDATE users
SET username = 'Пользователь ' || id
WHERE username IS NULL;

ALTER TABLE users ALTER COLUMN username SET NOT NULL;
