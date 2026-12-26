-- Test containers are reused between runs. CASCADE also empties every table that
-- references app_user, directly or through another table.
TRUNCATE TABLE app_user CASCADE;
