# Run as an administrator on a copy of Broville v11.3 with the lobby chunk loaded.
execute in minecraft:overworld unless loaded 1218 70 808 run return 0
execute in minecraft:overworld unless loaded 1214 68 804 run return 0
execute store result score #round mcb_lobby run mcmap round phase
execute if score #round mcb_lobby matches 1 run return 0
execute if score #loading mcb_lobby matches 1.. run return 0
execute in minecraft:overworld run fill 1214 68 804 1219 68 812 minecraft:smooth_stone
execute in minecraft:overworld run fill 1214 69 804 1219 72 812 minecraft:air
execute in minecraft:overworld run fill 1219 69 806 1219 70 810 minecraft:blue_concrete
execute in minecraft:overworld run setblock 1218 70 806 minecraft:oak_wall_sign[facing=west]
execute in minecraft:overworld run setblock 1218 70 807 minecraft:oak_wall_sign[facing=west]
execute in minecraft:overworld run setblock 1218 70 808 minecraft:oak_wall_sign[facing=west]
execute in minecraft:overworld run setblock 1218 70 809 minecraft:oak_wall_sign[facing=west]
execute in minecraft:overworld run setblock 1218 70 810 minecraft:oak_wall_sign[facing=west]
execute in minecraft:overworld run setblock 1218 69 809 minecraft:oak_wall_sign[facing=west]
execute in minecraft:overworld run setblock 1218 69 810 minecraft:oak_wall_sign[facing=west]
execute in minecraft:overworld run setblock 1219 71 808 minecraft:emerald_block
execute in minecraft:overworld run setworldspawn 1215 69 808 -90
gamerule spawnRadius 0
mcmap messages sync
function mcmap_lobby:install_signs
