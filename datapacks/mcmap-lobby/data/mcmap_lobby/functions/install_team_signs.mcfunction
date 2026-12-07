execute in minecraft:overworld if data block 1218 70 809 front_text.messages run data merge block 1218 70 809 {is_waxed:1b}
execute in minecraft:overworld if data block 1218 70 809 front_text.messages run data modify block 1218 70 809 front_text.messages set from storage mcmap:messages sign_team_red
execute in minecraft:overworld unless data block 1218 70 809 front_text.messages run tellraw @s {"nbt":"sign_red_missing","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute in minecraft:overworld if data block 1218 70 810 front_text.messages run data merge block 1218 70 810 {is_waxed:1b}
execute in minecraft:overworld if data block 1218 70 810 front_text.messages run data modify block 1218 70 810 front_text.messages set from storage mcmap:messages sign_team_yellow
execute in minecraft:overworld unless data block 1218 70 810 front_text.messages run tellraw @s {"nbt":"sign_yellow_missing","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute in minecraft:overworld if data block 1218 69 809 front_text.messages run data merge block 1218 69 809 {is_waxed:1b}
execute in minecraft:overworld if data block 1218 69 809 front_text.messages run data modify block 1218 69 809 front_text.messages set from storage mcmap:messages sign_team_blue
execute in minecraft:overworld unless data block 1218 69 809 front_text.messages run tellraw @s {"nbt":"sign_blue_missing","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute in minecraft:overworld if data block 1218 69 810 front_text.messages run data merge block 1218 69 810 {is_waxed:1b}
execute in minecraft:overworld if data block 1218 69 810 front_text.messages run data modify block 1218 69 810 front_text.messages set from storage mcmap:messages sign_team_green
execute in minecraft:overworld unless data block 1218 69 810 front_text.messages run tellraw @s {"nbt":"sign_green_missing","storage":"mcmap:messages","interpret":true,"color":"yellow"}
