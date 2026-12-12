package com.example.busbooking.architecture.commands.search;

import com.example.busbooking.architecture.commands.inventory.api.commands.Reserve;
import com.example.busbooking.architecture.commands.inventory.api.read.Stock;

/** Allowed to read stock, but deliberately builds a command as well. */
public class Finder {
    Stock stock;
    Reserve reserve;
}
