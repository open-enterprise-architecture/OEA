-- Who last changed the after value of a change of a delta `modified` (US-168, design D7 of
-- us-168-presence-and-concurrent-editing): the dialog "Modify entity" names this person at an attribute that
-- another person saved meanwhile. A capture sets the capturing person; an edit sets the editor for an added
-- attribute or another after value and keeps the person for the others. NULL: not known (rows from before this
-- migration, which stay NULL), a delta `new` and a value of the system.
ALTER TABLE entity_delta_property_values
    ADD COLUMN edited_by BIGINT REFERENCES persons (id);
