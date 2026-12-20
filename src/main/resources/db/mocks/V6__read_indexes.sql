create index booking_participant_time on booking(participant,created desc);
create index notice_recipient_time on inbox_notice(recipient,id desc);
create index delivery_recipient_id on delivery(recipient,id);
create index program_active_edition on program((data->>'editionId')) where active;
