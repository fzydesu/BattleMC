execute in minecraft:overworld if data block 1218 70 808 front_text.messages run data merge block 1218 70 808 {is_waxed:1b}
execute in minecraft:overworld if data block 1218 70 808 front_text.messages run data modify block 1218 70 808 front_text.messages set from storage mcmap:messages sign_start
execute in minecraft:overworld unless data block 1218 70 808 front_text.messages run tellraw @s {"nbt":"sign_start_missing","storage":"mcmap:messages","interpret":true,"color":"yellow"}
