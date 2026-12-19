package org.tubalabs.canai.http.mcp;

import java.util.List;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;

interface BoardToolSet {
  List<BoardTool> tools(BoardBaseDbo board);
}
