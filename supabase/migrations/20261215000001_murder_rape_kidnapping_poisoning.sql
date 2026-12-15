-- Four new case types (2026-12): murder, rape, kidnapping and poisoning.
-- They reuse evidence the app already has, so only the allowed types and their pools change;
-- professor_create_case reads the pools below and is unchanged. Existing cases are not touched.
-- The app mirrors the pools in CaseCatalog.kt. Redeploy submit-simulation with this migration:
-- submit-simulation/scoring.ts holds the answer key for the new types.

-- Allow the new case types.
do $$
declare c record;
begin
  for c in
    select conname from pg_constraint
    where conrelid = 'public.case_sessions'::regclass and contype = 'c'
      and pg_get_constraintdef(oid) ilike '%case_type%'
  loop
    execute format('alter table public.case_sessions drop constraint %I', c.conname);
  end loop;
end $$;
alter table public.case_sessions add constraint case_sessions_case_type_check
  check (case_type in ('theft', 'burglary', 'assault', 'homicide', 'shooting', 'drug_possession', 'robbery', 'vandalism',
                       'murder', 'rape', 'kidnapping', 'poisoning'));

-- Evidence types each case type may contain (mirrors the app's case catalogue).
create or replace function private.case_evidence_types(p_case_type text) returns text[]
language sql immutable set search_path = '' as $$
  select case p_case_type
    when 'theft'           then array['latent_print', 'questioned_document', 'shoe_print', 'hair_fiber', 'tool_mark',
                                      'wallet', 'jewelry_box', 'cigarette_butt', 'flashlight', 'handbag']
    when 'burglary'        then array['tool_mark', 'broken_glass', 'shoe_print', 'latent_print', 'hair_fiber',
                                      'crowbar', 'screwdriver', 'glove', 'torn_fabric', 'bolt_cutters', 'flashlight']
    when 'assault'         then array['bloodstain', 'blunt_weapon', 'hair_fiber', 'shoe_print', 'latent_print',
                                      'hammer', 'bloody_cloth', 'shoe', 'cigarette_butt', 'broken_bottle', 'brass_knuckles']
    when 'homicide'        then array['bloodstain', 'knife', 'latent_print', 'hair_fiber', 'shoe_print',
                                      'rope', 'bloody_cloth', 'drinking_glass', 'cigarette_butt', 'duct_tape', 'zip_ties']
    when 'murder'          then array['knife', 'questioned_document', 'bloodstain', 'bloody_cloth', 'rope', 'glove',
                                      'ski_mask', 'latent_print', 'hair_fiber', 'shoe_print', 'cigarette_butt']
    when 'rape'            then array['torn_fabric', 'hair_fiber', 'latent_print', 'shoe_print', 'bloodstain',
                                      'bloody_cloth', 'cell_phone', 'shoe', 'handbag', 'cigarette_butt']
    when 'kidnapping'      then array['zip_ties', 'duct_tape', 'rope', 'questioned_document', 'ski_mask', 'cell_phone',
                                      'glove', 'latent_print', 'hair_fiber', 'shoe_print', 'torn_fabric', 'handbag']
    when 'poisoning'       then array['drinking_glass', 'pill_bottle', 'syringe', 'latent_print', 'hair_fiber',
                                      'cell_phone', 'glove', 'shoe_print', 'cigarette_butt']
    when 'shooting'        then array['cartridge_case', 'bullet', 'firearm', 'bloodstain', 'latent_print',
                                      'magazine', 'cell_phone', 'bloody_cloth', 'shotgun_shell', 'ammo_box']
    when 'drug_possession' then array['drug_packet', 'digital_scale', 'questioned_document', 'latent_print', 'hair_fiber',
                                      'syringe', 'pill_bottle', 'cash_bundle', 'cell_phone', 'burnt_spoon', 'glass_pipe']
    when 'robbery'         then array['firearm', 'questioned_document', 'shoe_print', 'latent_print', 'hair_fiber',
                                      'ski_mask', 'cash_bundle', 'glove', 'cell_phone', 'duct_tape', 'zip_ties', 'handbag']
    when 'vandalism'       then array['broken_glass', 'blunt_weapon', 'shoe_print', 'latent_print', 'tool_mark',
                                      'spray_can', 'brick', 'hammer', 'shoe', 'paint_marker', 'broken_bottle']
    else array[]::text[]
  end
$$;
