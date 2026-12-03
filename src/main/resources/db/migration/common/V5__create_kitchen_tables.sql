CREATE TABLE kitchen_stock_item (
  id BIGSERIAL PRIMARY KEY,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
  created_by BIGINT REFERENCES user_t (id) ON DELETE SET NULL,
  updated_by BIGINT REFERENCES user_t (id) ON DELETE SET NULL,
  name VARCHAR(120) NOT NULL,
  name_key VARCHAR(120) NOT NULL UNIQUE,
  category VARCHAR(80) NOT NULL,
  essential BOOLEAN NOT NULL DEFAULT FALSE,
  low_or_out BOOLEAN NOT NULL DEFAULT FALSE,
  CONSTRAINT kitchen_stock_item_name_check
    CHECK (char_length(name) > 0 AND char_length(name) <= 120),
  CONSTRAINT kitchen_stock_item_name_key_check
    CHECK (char_length(name_key) > 0 AND char_length(name_key) <= 120),
  CONSTRAINT kitchen_stock_item_category_check
    CHECK (char_length(category) > 0 AND char_length(category) <= 80)
);

CREATE TABLE kitchen_shopping_list (
  id BIGSERIAL PRIMARY KEY,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
  created_by BIGINT REFERENCES user_t (id) ON DELETE SET NULL,
  updated_by BIGINT REFERENCES user_t (id) ON DELETE SET NULL,
  completed_at TIMESTAMP WITH TIME ZONE,
  current_slot SMALLINT,
  CONSTRAINT kitchen_shopping_list_current_slot_check
    CHECK (current_slot IS NULL OR current_slot = 1),
  CONSTRAINT kitchen_shopping_list_current_completed_check
    CHECK (
      (current_slot = 1 AND completed_at IS NULL)
      OR (current_slot IS NULL AND completed_at IS NOT NULL)
    )
);

CREATE UNIQUE INDEX kitchen_shopping_list_current_slot_unique
  ON kitchen_shopping_list (current_slot);

CREATE TABLE kitchen_shopping_entry (
  id BIGSERIAL PRIMARY KEY,
  list_id BIGINT NOT NULL REFERENCES kitchen_shopping_list (id) ON DELETE CASCADE,
  stock_item_id BIGINT REFERENCES kitchen_stock_item (id) ON DELETE SET NULL,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
  created_by BIGINT REFERENCES user_t (id) ON DELETE SET NULL,
  updated_by BIGINT REFERENCES user_t (id) ON DELETE SET NULL,
  name VARCHAR(120) NOT NULL,
  name_key VARCHAR(120) NOT NULL,
  category VARCHAR(80) NOT NULL,
  essential BOOLEAN NOT NULL DEFAULT FALSE,
  source VARCHAR(20) NOT NULL,
  bought BOOLEAN NOT NULL DEFAULT FALSE,
  CONSTRAINT kitchen_shopping_entry_name_check
    CHECK (char_length(name) > 0 AND char_length(name) <= 120),
  CONSTRAINT kitchen_shopping_entry_name_key_check
    CHECK (char_length(name_key) > 0 AND char_length(name_key) <= 120),
  CONSTRAINT kitchen_shopping_entry_category_check
    CHECK (char_length(category) > 0 AND char_length(category) <= 80),
  CONSTRAINT kitchen_shopping_entry_source_check
    CHECK (source IN ('ESSENTIAL_AUTO', 'MANUAL')),
  CONSTRAINT kitchen_shopping_entry_list_name_key
    UNIQUE (list_id, name_key)
);

INSERT INTO kitchen_shopping_list (current_slot) VALUES (1);
