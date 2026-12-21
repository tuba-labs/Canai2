package org.tubalabs.canai.board.memories;

record CategoryAliasDbo(String retired, String survivor) {
  CategoryAliasDbo {
    MemoryCategoryName.require(retired);
    MemoryCategoryName.require(survivor);
  }
}
