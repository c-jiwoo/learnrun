// Google Identity Services(https://accounts.google.com/gsi/client) 중 로그인 버튼에 쓰는 부분만 적는다.
type GoogleCredentialResponse = { credential: string };

interface Window {
  google?: {
    accounts: {
      id: {
        initialize(options: {
          client_id: string;
          nonce: string;
          callback: (response: GoogleCredentialResponse) => void;
          auto_select?: boolean;
          use_fedcm_for_prompt?: boolean;
        }): void;
        renderButton(
          parent: HTMLElement,
          options: {
            theme?: "outline" | "filled_blue";
            size?: "large";
            text?: "signin_with";
            locale?: string;
          },
        ): void;
      };
    };
  };
}
