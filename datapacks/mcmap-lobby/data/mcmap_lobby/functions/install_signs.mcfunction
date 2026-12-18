execute in minecraft:overworld if block 1219 71 808 minecraft:emerald_block run function mcmap_lobby:repair_backing
execute in minecraft:overworld if data block 1218 70 806 front_text.messages run data merge block 1218 70 806 {is_waxed:1b}
execute in minecraft:overworld if data block 1218 70 806 front_text.messages run data modify block 1218 70 806 front_text.messages set from storage mcmap:messages sign_select
execute in minecraft:overworld if data block 1218 70 806 front_text.messages run function mcmap_lobby:map/show
execute in minecraft:overworld unless data block 1218 70 806 front_text.messages run tellraw @s {"nbt":"sign_select_missing","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute in minecraft:overworld if data block 1218 70 807 front_text.messages run data merge block 1218 70 807 {is_waxed:1b}
execute in minecraft:overworld if data block 1218 70 807 front_text.messages run data modify block 1218 70 807 front_text.messages set from storage mcmap:messages sign_load
execute in minecraft:overworld unless data block 1218 70 807 front_text.messages run tellraw @s {"nbt":"sign_load_missing","storage":"mcmap:messages","interpret":true,"color":"yellow"}
function mcmap_lobby:install_team_signs
function mcmap_lobby:install_start_sign
tellraw @s {"nbt":"sign_install_done","storage":"mcmap:messages","interpret":true,"color":"green"}
