cmake_minimum_required(VERSION 3.22.1)
project(lumen_discord LANGUAGES CXX)

find_package(discord_partner_sdk REQUIRED CONFIG)

add_library(lumen_discord SHARED discord_presence.cpp)
target_compile_features(lumen_discord PRIVATE cxx_std_20)
target_link_libraries(lumen_discord PRIVATE discord_partner_sdk::discord_partner_sdk log)
